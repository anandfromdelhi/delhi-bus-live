package com.cityzip.live.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import androidx.core.content.ContextCompat
import com.cityzip.live.model.JourneyStopDto
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserGtcrnModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineSpeechDenoiser
import com.k2fsa.sherpa.onnx.OnlineSpeechDenoiserConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * On-device, RAM-only Metro announcement listening engine powered by:
 * 1. Android hardware [NoiseSuppressor] + [AutomaticGainControl]
 * 2. Sherpa-ONNX Silero VAD ([Vad]) for speech vs. rail/tunnel noise segmentation
 * 3. Sherpa-ONNX GTCRN ([OnlineSpeechDenoiser]) for speech enhancement
 * 4. Sherpa-ONNX Streaming Zipformer ([OnlineRecognizer]) with dynamic route hotwords
 *
 * Raw audio is never saved to disk or transmitted off-device.
 */
class MetroAudioListenerEngine(
    private val context: Context,
) {
    private var vad: Vad? = null
    private var denoiser: OnlineSpeechDenoiser? = null
    private var recognizer: OnlineRecognizer? = null
    private var hotwordEncoder: BpeHotwordEncoder? = null
    private var audioRecord: AudioRecord? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var gainControl: AutomaticGainControl? = null
    private var listenJob: Job? = null

    @Volatile
    var isListening: Boolean = false
        private set

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        stopsProvider: () -> List<JourneyStopDto>,
        currentIndexProvider: () -> Int,
        onAnnouncementDetected: (MetroAudioEvent) -> Unit,
    ): Boolean {
        if (!hasRecordPermission() || isListening) return false

        val minBufBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(FRAME_SAMPLES * 4)

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBufBytes,
            )
        }.getOrNull() ?: return false

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }

        audioRecord = recorder
        attachAudioEffects(recorder.audioSessionId)
        isListening = true

        listenJob = scope.launch(Dispatchers.Default) {
            val activeVad = ensureVadLoaded()
            val activeRecognizer = ensureRecognizerLoaded()
            val activeDenoiser = ensureDenoiserLoaded()
            if (activeVad == null || activeRecognizer == null) {
                stop()
                return@launch
            }
            activeVad.reset()

            val shortBuf = ShortArray(FRAME_SAMPLES)
            val floatBuf = FloatArray(FRAME_SAMPLES)
            runCatching { recorder.startRecording() }.onFailure {
                stop()
                return@launch
            }

            try {
                while (isActive && isListening) {
                    val readCount = recorder.read(shortBuf, 0, FRAME_SAMPLES)
                    if (readCount <= 0) continue
                    for (i in 0 until readCount) {
                        floatBuf[i] = shortBuf[i] / 32768.0f
                    }
                    val frame = if (readCount == FRAME_SAMPLES) floatBuf else floatBuf.copyOf(readCount)
                    activeVad.acceptWaveform(frame)

                    while (!activeVad.empty() && isActive && isListening) {
                        val segment = activeVad.front()
                        activeVad.pop()
                        val rawPcm = segment.samples
                        if (rawPcm.size < MIN_SEGMENT_SAMPLES) continue

                        val enhancedPcm = enhanceSpeech(activeDenoiser, rawPcm)
                        val stops = stopsProvider()
                        val currentIdx = currentIndexProvider()
                        val hotwords = buildRouteHotwords(stops, currentIdx)
                        val transcript = decodeUtterance(activeRecognizer, enhancedPcm, hotwords)
                        if (transcript.isNotBlank()) {
                            val event = MetroAnnouncementMatcher.parseAnnouncement(
                                transcript = transcript,
                                stops = stops,
                                currentStopIndex = currentIdx,
                            )
                            if (event != null) {
                                onAnnouncementDetected(event)
                            }
                        }
                    }
                }
            } finally {
                releaseAudioEffects()
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                audioRecord = null
                isListening = false
            }
        }
        return true
    }

    fun stop() {
        isListening = false
        listenJob?.cancel()
        listenJob = null
        releaseAudioEffects()
        audioRecord?.let { rec ->
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
        audioRecord = null
        vad?.let { runCatching { it.reset() } }
    }

    fun release() {
        stop()
        vad?.let { runCatching { it.release() } }
        vad = null
        denoiser?.let { runCatching { it.release() } }
        denoiser = null
        recognizer?.let { runCatching { it.release() } }
        recognizer = null
        hotwordEncoder = null
    }

    private fun attachAudioEffects(sessionId: Int) {
        releaseAudioEffects()
        runCatching {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
        }
        runCatching {
            if (AutomaticGainControl.isAvailable()) {
                gainControl = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            }
        }
    }

    private fun releaseAudioEffects() {
        noiseSuppressor?.let { runCatching { it.release() } }
        noiseSuppressor = null
        gainControl?.let { runCatching { it.release() } }
        gainControl = null
    }

    private fun ensureVadLoaded(): Vad? {
        vad?.let { return it }
        return runCatching {
            val silero = SileroVadModelConfig(
                model = "audio/silero_vad.onnx",
                threshold = 0.50f,
                minSilenceDuration = 0.60f,
                minSpeechDuration = 0.40f,
                windowSize = FRAME_SAMPLES,
                maxSpeechDuration = 10.0f,
            )
            val config = VadModelConfig(
                sileroVadModelConfig = silero,
                sampleRate = SAMPLE_RATE_HZ,
                numThreads = 1,
                provider = "cpu",
                debug = false,
            )
            Vad(context.assets, config).also { vad = it }
        }.getOrNull()
    }

    private fun ensureDenoiserLoaded(): OnlineSpeechDenoiser? {
        denoiser?.let { return it }
        return runCatching {
            val gtcrn = OfflineSpeechDenoiserGtcrnModelConfig(
                model = "audio/gtcrn_simple.onnx",
            )
            val modelConfig = OfflineSpeechDenoiserModelConfig(
                gtcrn = gtcrn,
                numThreads = 1,
                debug = false,
                provider = "cpu",
            )
            val config = OnlineSpeechDenoiserConfig(model = modelConfig)
            OnlineSpeechDenoiser(context.assets, config).also { denoiser = it }
        }.getOrNull()
    }

    private fun ensureRecognizerLoaded(): OnlineRecognizer? {
        recognizer?.let { return it }
        return runCatching {
            if (hotwordEncoder == null) {
                context.assets.open(TOKENS_ASSET_PATH).bufferedReader().use { reader ->
                    hotwordEncoder = BpeHotwordEncoder.fromTokensLines(reader.readLines())
                }
            }
            val transducer = OnlineTransducerModelConfig().apply {
                encoder = "zipformer_en_20m/encoder-epoch-99-avg-1.int8.onnx"
                decoder = "zipformer_en_20m/decoder-epoch-99-avg-1.onnx"
                joiner = "zipformer_en_20m/joiner-epoch-99-avg-1.int8.onnx"
            }
            val modelConfig = OnlineModelConfig().apply {
                this.transducer = transducer
                tokens = TOKENS_ASSET_PATH
                numThreads = 2
                debug = false
                provider = "cpu"
                modelType = "zipformer"
            }
            val config = OnlineRecognizerConfig().apply {
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE_HZ, featureDim = 80)
                this.modelConfig = modelConfig
                decodingMethod = "modified_beam_search"
                maxActivePaths = 4
                hotwordsScore = 2.5f
            }
            OnlineRecognizer(context.assets, config).also { recognizer = it }
        }.getOrNull()
    }

    private fun enhanceSpeech(activeDenoiser: OnlineSpeechDenoiser?, rawPcm: FloatArray): FloatArray {
        if (activeDenoiser == null) return rawPcm
        return runCatching {
            activeDenoiser.reset()
            val head = activeDenoiser.run(rawPcm, SAMPLE_RATE_HZ).samples
            val tail = activeDenoiser.flush().samples
            if (tail.isEmpty()) head else head + tail
        }.getOrDefault(rawPcm)
    }

    private fun buildRouteHotwords(stops: List<JourneyStopDto>, currentStopIndex: Int): String {
        val encoder = hotwordEncoder ?: return ""
        val phrases = LinkedHashSet<String>()
        if (stops.isNotEmpty()) {
            val startIdx = currentStopIndex.coerceIn(0, stops.lastIndex)
            val endIdx = (startIdx + 4).coerceAtMost(stops.lastIndex)
            for (i in startIdx..endIdx) {
                val name = stops[i].name.trim()
                if (name.length >= 3) phrases.add(name)
            }
        }
        phrases.addAll(CORE_PA_PHRASES)
        return encoder.encodePhrases(phrases)
    }

    private fun decodeUtterance(
        rec: OnlineRecognizer,
        pcm: FloatArray,
        hotwords: String,
    ): String {
        return runCatching {
            val stream = if (hotwords.isNotBlank()) rec.createStream(hotwords) else rec.createStream()
            try {
                stream.acceptWaveform(pcm, SAMPLE_RATE_HZ)
                stream.acceptWaveform(TAIL_SILENCE, SAMPLE_RATE_HZ)
                stream.inputFinished()
                while (rec.isReady(stream)) {
                    rec.decode(stream)
                }
                rec.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        }.getOrDefault("")
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 16_000
        private const val FRAME_SAMPLES = 512 // 32 ms, matches Silero VAD windowSize
        private const val MIN_SEGMENT_SAMPLES = 8_000 // 0.5 s minimum speech segment
        private const val TOKENS_ASSET_PATH = "zipformer_en_20m/tokens.txt"
        private val TAIL_SILENCE = FloatArray(4_800) // 300 ms tail padding to flush final Zipformer frames
        private val CORE_PA_PHRASES = listOf(
            "NEXT STATION",
            "THIS STATION",
            "DOORS WILL OPEN",
            "LEFT",
            "RIGHT",
            "INTERCHANGE",
            "DELAYED",
        )
    }
}

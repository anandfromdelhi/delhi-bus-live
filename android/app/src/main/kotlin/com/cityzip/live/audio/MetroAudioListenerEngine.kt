package com.cityzip.live.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.cityzip.live.model.JourneyStopDto
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * On-device, RAM-only Metro announcement listening engine powered by a bundled
 * Sherpa-ONNX Whisper-tiny int8 bilingual (EN + HI) model gated by [AcousticAnnouncementGate].
 *
 * Raw audio is never saved to disk or transmitted off-device.
 */
class MetroAudioListenerEngine(
    private val context: Context,
) {
    private var recognizer: OfflineRecognizer? = null
    private var audioRecord: AudioRecord? = null
    private var listenJob: Job? = null
    private val gate = AcousticAnnouncementGate(SAMPLE_RATE_HZ)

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
        gate.reset()
        isListening = true

        listenJob = scope.launch(Dispatchers.Default) {
            val activeRecognizer = ensureRecognizerLoaded()
            if (activeRecognizer == null) {
                stop()
                return@launch
            }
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
                    val utterancePcm = gate.processFrame(frame) ?: continue

                    val transcript = decodeUtterance(activeRecognizer, utterancePcm)
                    if (transcript.isNotBlank()) {
                        val event = MetroAnnouncementMatcher.parseAnnouncement(
                            transcript = transcript,
                            stops = stopsProvider(),
                            currentStopIndex = currentIndexProvider(),
                        )
                        if (event != null) {
                            onAnnouncementDetected(event)
                        }
                    }
                }
            } finally {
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
        audioRecord?.let { rec ->
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
        audioRecord = null
        gate.reset()
    }

    fun release() {
        stop()
        recognizer?.let { rec ->
            runCatching { rec.release() }
        }
        recognizer = null
    }

    private fun ensureRecognizerLoaded(): OfflineRecognizer? {
        recognizer?.let { return it }
        return runCatching {
            val whisper = OfflineWhisperModelConfig().apply {
                encoder = "whisper_tiny/tiny-encoder.int8.onnx"
                decoder = "whisper_tiny/tiny-decoder.int8.onnx"
                language = "" // Bilingual auto-detect (Hindi + English)
                task = "transcribe"
                tailPaddings = 1000
            }
            val modelConfig = OfflineModelConfig().apply {
                this.whisper = whisper
                tokens = "whisper_tiny/tiny-tokens.txt"
                numThreads = 2
                debug = false
                provider = "cpu"
                modelType = "whisper"
            }
            val config = OfflineRecognizerConfig().apply {
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE_HZ, featureDim = 80)
                this.modelConfig = modelConfig
                decodingMethod = "greedy_search"
            }
            OfflineRecognizer(context.assets, config).also { recognizer = it }
        }.getOrNull()
    }

    private fun decodeUtterance(rec: OfflineRecognizer, pcm: FloatArray): String {
        return runCatching {
            val stream = rec.createStream()
            try {
                stream.acceptWaveform(pcm, SAMPLE_RATE_HZ)
                rec.decode(stream)
                rec.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        }.getOrDefault("")
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 16_000
        private const val FRAME_SAMPLES = 512 // 32 ms
    }
}

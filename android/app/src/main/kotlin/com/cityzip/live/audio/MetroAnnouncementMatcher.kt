package com.cityzip.live.audio

import com.cityzip.live.model.JourneyStopDto
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class MetroAudioEvent(
    val rawTranscript: String,
    val matchedStopIndex: Int? = null,
    val matchedStopId: String? = null,
    val matchedStopName: String? = null,
    val isApproaching: Boolean = true,
    val doorSide: String? = null,
    val isInterchangeCue: Boolean = false,
    val isDelayCue: Boolean = false,
    val delayReason: String = "",
)

/**
 * Stage 1 RAM-only acoustic gate distinguishing DMRC PA chimes & announcements from
 * low-frequency train/tunnel rumble and diffuse passenger chatter.
 */
class AcousticAnnouncementGate(
    private val sampleRateHz: Int = 16_000,
) {
    private var noiseFloorRms = 0.012
    private var inUtterance = false
    private var speechFrames = 0
    private var silenceFrames = 0
    private val buffer = ArrayList<Float>(sampleRateHz * 7)

    fun reset() {
        noiseFloorRms = 0.012
        inUtterance = false
        speechFrames = 0
        silenceFrames = 0
        buffer.clear()
    }

    /**
     * Ingests a 32 ms (512-sample) float PCM frame in [-1f, 1f].
     * Returns a completed utterance PCM array when an announcement segment ends, or null otherwise.
     */
    fun processFrame(frame: FloatArray): FloatArray? {
        if (frame.isEmpty()) return null
        var sumSq = 0.0
        for (s in frame) sumSq += s * s
        val rms = sqrt(sumSq / frame.size)

        // Compare speech/chime band (900 Hz, 1400 Hz, 2100 Hz) against low-frequency tunnel rumble (180 Hz)
        val speechEnergy = goertzelPower(frame, 900.0) +
            goertzelPower(frame, 1400.0) +
            goertzelPower(frame, 2100.0)
        val rumbleEnergy = goertzelPower(frame, 180.0) + 1e-9
        val paSpectralRatio = speechEnergy / (speechEnergy + rumbleEnergy)

        val isPaActive = rms > max(MIN_SPEECH_RMS, noiseFloorRms * SNR_TRIGGER_MULT) &&
            paSpectralRatio >= MIN_PA_SPECTRAL_RATIO

        if (!inUtterance) {
            if (isPaActive) {
                speechFrames += 1
                for (s in frame) buffer.add(s)
                if (speechFrames >= START_TRIGGER_FRAMES) {
                    inUtterance = true
                    silenceFrames = 0
                }
            } else {
                // Slowly adapt noise floor strictly during non-PA background frames
                noiseFloorRms = (0.94 * noiseFloorRms + 0.06 * rms).coerceIn(0.005, 0.08)
                speechFrames = 0
                buffer.clear()
            }
            return null
        }

        // Currently capturing announcement segment
        for (s in frame) buffer.add(s)
        if (isPaActive || rms > noiseFloorRms * 1.6) {
            silenceFrames = 0
        } else {
            silenceFrames += 1
        }

        val maxSamples = sampleRateHz * MAX_UTTERANCE_SEC
        val minSamples = (sampleRateHz * MIN_UTTERANCE_SEC).toInt()
        if (buffer.size >= maxSamples || silenceFrames >= END_SILENCE_FRAMES) {
            val result = if (buffer.size >= minSamples) {
                buffer.toFloatArray()
            } else {
                null
            }
            inUtterance = false
            speechFrames = 0
            silenceFrames = 0
            buffer.clear()
            return result
        }
        return null
    }

    private fun goertzelPower(samples: FloatArray, targetHz: Double): Double {
        val omega = 2.0 * PI * targetHz / sampleRateHz
        val coeff = 2.0 * cos(omega)
        var sPrev = 0.0
        var sPrev2 = 0.0
        for (x in samples) {
            val s = x + coeff * sPrev - sPrev2
            sPrev2 = sPrev
            sPrev = s
        }
        return max(0.0, sPrev2 * sPrev2 + sPrev * sPrev - coeff * sPrev * sPrev2)
    }

    companion object {
        private const val MIN_SPEECH_RMS = 0.012
        private const val SNR_TRIGGER_MULT = 1.75
        private const val MIN_PA_SPECTRAL_RATIO = 0.30
        private const val START_TRIGGER_FRAMES = 3 // ~96 ms
        private const val END_SILENCE_FRAMES = 22 // ~700 ms
        private const val MIN_UTTERANCE_SEC = 1.0
        private const val MAX_UTTERANCE_SEC = 10
    }
}

/**
 * Parses bilingual (English + Hindi) Metro announcement transcripts constrained to upcoming route stops.
 */
object MetroAnnouncementMatcher {

    fun parseAnnouncement(
        transcript: String,
        stops: List<JourneyStopDto>,
        currentStopIndex: Int,
    ): MetroAudioEvent? {
        val raw = transcript.trim()
        if (raw.length < 4 || stops.isEmpty()) return null

        val lowerRaw = raw.lowercase()
        val latinNorm = normalizeForMatch(devanagariToLatin(lowerRaw))
        if (latinNorm.isBlank()) return null

        val doorSide = detectDoorSide(lowerRaw, latinNorm)
        val isDelayCue = detectDelayCue(lowerRaw, latinNorm)
        val isInterchangeCue = detectInterchangeCue(lowerRaw, latinNorm)
        val isArrivalNow = lowerRaw.contains("this station is") ||
            lowerRaw.contains("arriving at") ||
            lowerRaw.contains("terminates here") ||
            lowerRaw.contains("यह स्टेशन") ||
            latinNorm.contains("yah station")
        val isApproaching = !isArrivalNow

        // Constrain search to current..current+3 upcoming stops so random chatter can't jump lines
        val startIdx = currentStopIndex.coerceIn(0, stops.lastIndex)
        val endIdx = (startIdx + 3).coerceAtMost(stops.lastIndex)

        var bestIdx: Int? = null
        var bestScore = 0.0
        for (i in startIdx..endIdx) {
            val candNameNorm = normalizeForMatch(stops[i].name)
            if (candNameNorm.length < 3) continue
            val score = matchScore(latinNorm, candNameNorm)
            if (score > bestScore) {
                bestScore = score
                bestIdx = i
            }
        }

        val acceptedIdx = if (bestScore >= 0.72) bestIdx else null
        if (acceptedIdx == null && doorSide == null && !isDelayCue && !isInterchangeCue) {
            return null
        }

        val matchedStop = acceptedIdx?.let { stops.getOrNull(it) }
        return MetroAudioEvent(
            rawTranscript = raw,
            matchedStopIndex = acceptedIdx,
            matchedStopId = matchedStop?.stopId,
            matchedStopName = matchedStop?.name,
            isApproaching = isApproaching,
            doorSide = doorSide,
            isInterchangeCue = isInterchangeCue,
            isDelayCue = isDelayCue,
            delayReason = if (isDelayCue) raw.take(120) else "",
        )
    }

    private fun detectDoorSide(rawLower: String, latinNorm: String): String? {
        val hasLeft = rawLower.contains("left") ||
            rawLower.contains("बाईं") ||
            rawLower.contains("बाएं") ||
            latinNorm.contains("bain") ||
            latinNorm.contains("bayin") ||
            latinNorm.contains("baen")
        val hasRight = rawLower.contains("right") ||
            rawLower.contains("दाईं") ||
            rawLower.contains("दाएं") ||
            latinNorm.contains("dain") ||
            latinNorm.contains("dayin") ||
            latinNorm.contains("daen")
        return when {
            hasLeft && !hasRight -> "LEFT"
            hasRight && !hasLeft -> "RIGHT"
            else -> null
        }
    }

    private fun detectDelayCue(rawLower: String, latinNorm: String): Boolean {
        val cues = listOf(
            "delay", "delayed", "technical", "inconvenience", "held up", "shortly",
            "विलंब", "देरी", "रुकी", "प्रतीक्षा", "असुविधा",
        )
        val latinCues = listOf("vilamb", "deri", "ruki", "pratiksha", "asuvidha")
        return cues.any { rawLower.contains(it) } || latinCues.any { latinNorm.contains(it) }
    }

    private fun detectInterchangeCue(rawLower: String, latinNorm: String): Boolean {
        val cues = listOf("interchange", "change here", "change for", "बदलें", "इंटरचेंज")
        val latinCues = listOf("interchange", "badlen", "badle")
        return cues.any { rawLower.contains(it) } || latinCues.any { latinNorm.contains(it) }
    }

    internal fun matchScore(transcriptNorm: String, stationNorm: String): Double {
        if (transcriptNorm.contains(stationNorm)) return 1.0
        val tTokens = transcriptNorm.split(" ").filter { it.length >= 2 }
        val sTokens = stationNorm.split(" ").filter { it.length >= 2 }
        if (tTokens.isEmpty() || sTokens.isEmpty()) return 0.0

        // Sliding window over transcript tokens matching station token count
        val winSize = sTokens.size
        var best = 0.0
        if (tTokens.size >= winSize) {
            for (start in 0..(tTokens.size - winSize)) {
                val slice = tTokens.subList(start, start + winSize).joinToString(" ")
                val sim = normalizedSimilarity(slice, stationNorm)
                if (sim > best) best = sim
            }
        }
        // Also compare individual prominent station tokens (>= 4 chars) for partial noisy captures
        for (st in sTokens) {
            if (st.length < 4) continue
            for (tt in tTokens) {
                val sim = normalizedSimilarity(tt, st) * if (sTokens.size == 1) 1.0 else 0.88
                if (sim > best) best = sim
            }
        }
        return best
    }

    private fun normalizedSimilarity(a: String, b: String): Double {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1.0
        val dist = levenshtein(a, b)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                dp[j] = if (a[i - 1] == b[j - 1]) {
                    prev
                } else {
                    1 + min(prev, min(dp[j], dp[j - 1]))
                }
                prev = temp
            }
        }
        return dp[b.length]
    }

    internal fun normalizeForMatch(raw: String): String {
        return raw.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\b(metro|station|gate|next|is|the|doors|will|open|on)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /** Lightweight phonetic Devanagari-to-Latin transliterator so Hindi ASR matches DMRC station names. */
    internal fun devanagariToLatin(input: String): String {
        val cleaned = input
            .replace("\u0921\u093C", "r") // ड़
            .replace("\u0922\u093C", "rh") // ढ़
            .replace("\u091C\u093C", "z") // ज़
            .replace("\u092B\u093C", "f") // फ़
            .replace("\u093C", "")
        val out = StringBuilder(cleaned.length * 2)
        for (i in cleaned.indices) {
            val ch = cleaned[i]
            val mapped = DEVANAGARI_MAP[ch]
            if (mapped != null) {
                out.append(mapped)
                if (ch in DEVANAGARI_CONSONANTS) {
                    val next = cleaned.getOrNull(i + 1)
                    if (next == null || (next !in DEVANAGARI_SIGNS && next != '\u094D')) {
                        if (next != null && !next.isWhitespace()) {
                            out.append('a')
                        }
                    }
                }
            } else {
                out.append(ch)
            }
        }
        return out.toString()
    }

    private val DEVANAGARI_CONSONANTS: Set<Char> = setOf(
        'क', 'ख', 'ग', 'घ', 'च', 'छ', 'ज', 'झ', 'ट', 'ठ', 'ड', 'ढ', 'ण',
        'त', 'थ', 'द', 'ध', 'न', 'प', 'फ', 'ब', 'भ', 'म', 'य', 'र', 'ल',
        'व', 'श', 'ष', 'स', 'ह',
    )

    private val DEVANAGARI_SIGNS: Set<Char> = setOf(
        'ा', 'ि', 'ी', 'ु', 'ू', 'े', 'ै', 'ो', 'ौ', 'ृ',
    )

    private val DEVANAGARI_MAP: Map<Char, String> = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo",
        'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au",
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'च' to "ch", 'छ' to "chh",
        'ज' to "j", 'झ' to "jh", 'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh",
        'ण' to "n", 'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh", 'ष' to "sh",
        'स' to "s", 'ह' to "h",
        'ा' to "a", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo",
        'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au", 'ं' to "n", 'ँ' to "n",
        '्' to "", 'ृ' to "ri",
    )
}

/**
 * Encodes English phrases (such as upcoming Metro station names) into space-separated
 * SentencePiece BPE tokens from `tokens.txt` for Sherpa-ONNX `modified_beam_search` hotwords.
 */
class BpeHotwordEncoder(
    private val vocab: Set<String>,
) {
    private val maxTokenLen: Int = vocab.maxOfOrNull { it.length } ?: 1

    fun encodePhrase(phrase: String): String {
        val words = phrase
            .uppercase()
            .replace(NON_ALPHA_REGEX, " ")
            .trim()
            .split(WHITESPACE_REGEX)
            .filter { it.isNotBlank() }
        if (words.isEmpty()) return ""

        val outTokens = ArrayList<String>(words.size * 3)
        for (word in words) {
            val target = "\u2581$word"
            var idx = 0
            while (idx < target.length) {
                val maxEnd = min(target.length, idx + maxTokenLen)
                var matched: String? = null
                for (end in maxEnd downTo idx + 1) {
                    val sub = target.substring(idx, end)
                    if (sub in vocab) {
                        matched = sub
                        break
                    }
                }
                if (matched == null) return ""
                outTokens.add(matched)
                idx += matched.length
            }
        }
        return outTokens.joinToString(" ")
    }

    fun encodePhrases(phrases: Iterable<String>): String {
        return phrases
            .map { encodePhrase(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n")
    }

    companion object {
        private val NON_ALPHA_REGEX = Regex("[^A-Z ]+")
        private val WHITESPACE_REGEX = Regex("\\s+")

        fun fromTokensLines(lines: Iterable<String>): BpeHotwordEncoder {
            val vocab = HashSet<String>()
            for (line in lines) {
                val tok = line.trimEnd().substringBefore(' ')
                if (tok.isNotEmpty() && !tok.startsWith("<") && !tok.startsWith("#")) {
                    vocab.add(tok)
                }
            }
            return BpeHotwordEncoder(vocab)
        }
    }
}

package com.delhibus.live.ui.corridor

import androidx.compose.runtime.Immutable
import com.delhibus.live.model.StopDto
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max

enum class CompassDirection(
    val code: String,
    val arrow: String,
    val label: String,
    val iconDegrees: Float,
    val sortOrder: Int,
) {
    NORTH("N", "↑", "North", 0f, 0),
    EAST("E", "→", "East", 90f, 1),
    SOUTH("S", "↓", "South", 180f, 2),
    WEST("W", "←", "West", 270f, 3),
}

@Immutable
data class StopGroup(
    val key: String,
    val stops: List<StopDto>,
)

fun StopDto.compassDirection(): CompassDirection? {
    when (roadDir.trim().uppercase()) {
        "N" -> return CompassDirection.NORTH
        "E" -> return CompassDirection.EAST
        "S" -> return CompassDirection.SOUTH
        "W" -> return CompassDirection.WEST
    }
    val deg = bearingDeg ?: return null
    if (deg.isNaN()) return null
    val norm = ((deg % 360.0) + 360.0) % 360.0
    return when {
        norm < 45.0 || norm >= 315.0 -> CompassDirection.NORTH
        norm < 135.0 -> CompassDirection.EAST
        norm < 225.0 -> CompassDirection.SOUTH
        else -> CompassDirection.WEST
    }
}

private val PUNCT_REGEX = Regex("[/,\\-().]+")
private val WS_REGEX = Regex("\\s+")
private val DIGIT_REGEX = Regex("\\d+")
private val ALPHA_NUM_SPLIT_REGEX = Regex("(?<=[a-z])(?=\\d)|(?<=\\d)(?=[a-z])")
private const val METERS_PER_DEG_LAT = 111_132.92
private val METERS_PER_DEG_LON_DELHI = 111_412.84 * cos(Math.toRadians(28.6139))

private fun approxDistanceMeters(a: StopDto, b: StopDto): Double {
    val dx = (b.lon - a.lon) * METERS_PER_DEG_LON_DELHI
    val dy = (b.lat - a.lat) * METERS_PER_DEG_LAT
    return hypot(dx, dy)
}

private fun canonicalTokens(name: String): List<String> {
    val cleaned = PUNCT_REGEX.replace(name.lowercase(), " ")
        .let { ALPHA_NUM_SPLIT_REGEX.replace(it, " ") }
    return cleaned.split(WS_REGEX)
        .filter { it.isNotEmpty() && it != "and" }
        .distinct()
        .sorted()
}

private fun levenshteinSimilarity(a: String, b: String): Double {
    val maxLen = max(a.length, b.length)
    if (maxLen == 0) return 1.0
    var prev = IntArray(b.length + 1) { it }
    var curr = IntArray(b.length + 1)
    for (i in 1..a.length) {
        curr[0] = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            curr[j] = minOf(
                curr[j - 1] + 1,
                prev[j] + 1,
                prev[j - 1] + cost,
            )
        }
        val tmp = prev
        prev = curr
        curr = tmp
    }
    return 1.0 - (prev[b.length].toDouble() / maxLen.toDouble())
}

fun areSimilarStopNames(nameA: String, nameB: String): Boolean {
    val a = WS_REGEX.replace(nameA.trim().lowercase(), " ")
    val b = WS_REGEX.replace(nameB.trim().lowercase(), " ")
    if (a == b) return true

    val digitsA = DIGIT_REGEX.findAll(a).map { it.value }.toSortedSet()
    val digitsB = DIGIT_REGEX.findAll(b).map { it.value }.toSortedSet()
    if (digitsA != digitsB) return false

    val toksA = canonicalTokens(a)
    val toksB = canonicalTokens(b)
    if (toksA.isEmpty() || toksB.isEmpty()) return false
    if (toksA == toksB) return true
    if (kotlin.math.abs(toksA.size - toksB.size) > 1) return false

    if (levenshteinSimilarity(toksA.joinToString(" "), toksB.joinToString(" ")) >= 0.84) {
        return true
    }

    val (short, long) = if (toksA.size <= toksB.size) toksA to toksB else toksB to toksA
    val used = BooleanArray(long.size)
    for (t in short) {
        var bestIdx = -1
        var bestRatio = 0.0
        for (j in long.indices) {
            if (used[j]) continue
            val ratio = if (t == long[j]) 1.0 else levenshteinSimilarity(t, long[j])
            if (ratio > bestRatio) {
                bestRatio = ratio
                bestIdx = j
            }
        }
        if (bestRatio < 0.78 || bestIdx < 0) return false
        used[bestIdx] = true
    }
    return true
}

fun areSameRoadGroup(a: StopDto, b: StopDto, maxDistMeters: Double = 600.0): Boolean {
    if (a.stopId == b.stopId) return true
    if (a.lat != 0.0 && a.lon != 0.0 && b.lat != 0.0 && b.lon != 0.0) {
        if (approxDistanceMeters(a, b) > maxDistMeters) return false
    } else if (!a.name.trim().equals(b.name.trim(), ignoreCase = true)) {
        return false
    }
    return areSimilarStopNames(a.name, b.name)
}

fun groupOppositeRoadStops(stops: List<StopDto>): List<StopGroup> {
    if (stops.isEmpty()) return emptyList()
    val unique = stops.distinctBy { it.stopId }
    val used = BooleanArray(unique.size)
    val groups = mutableListOf<StopGroup>()

    for (i in unique.indices) {
        if (used[i]) continue
        used[i] = true
        val anchor = unique[i]
        val members = mutableListOf(anchor)
        for (j in (i + 1) until unique.size) {
            if (!used[j] && areSameRoadGroup(anchor, unique[j])) {
                used[j] = true
                members.add(unique[j])
            }
        }
        val ordered = if (members.size > 1) {
            members.sortedWith(
                compareBy<StopDto>(
                    { it.compassDirection()?.sortOrder ?: 99 },
                    { it.distanceM ?: it.distanceFromUserM ?: Double.MAX_VALUE },
                    { it.name.lowercase() },
                    { it.stopId },
                )
            )
        } else {
            members
        }
        groups.add(
            StopGroup(
                key = ordered.joinToString("_") { it.stopId },
                stops = ordered,
            )
        )
    }
    return groups
}

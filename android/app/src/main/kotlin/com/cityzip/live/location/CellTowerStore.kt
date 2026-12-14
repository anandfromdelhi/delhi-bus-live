package com.cityzip.live.location

import com.cityzip.live.model.JourneyStopDto
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ObservedCell(
    val key: String,
    val dbm: Int,
    val isRegistered: Boolean,
)

@Serializable
data class CellTowerRecord(
    val key: String,
    val meanLat: Double,
    val meanLon: Double,
    val spreadRadiusM: Double = 250.0,
    val sampleCount: Int = 1,
    val lastSeenMs: Long = 0L,
    val stopIds: List<String> = emptyList(),
    val pendingUpload: Boolean = false,
    val source: String = "gps",
)

@Serializable
private data class CellTowerDiskPayload(
    val version: Int = 1,
    val records: List<CellTowerRecord> = emptyList(),
)

data class CellLocalizationMatch(
    val estimatedDistM: Double,
    val spreadM: Double,
    val matchedTowerCount: Int,
)

data class CellStoreStats(
    val towerCount: Int,
    val sizeBytes: Long,
)

/**
 * Bounded, bloat-free local store mapping cellular towers to stop corridors & centroids.
 *
 * - Updates each unique cell tower in-place (O(1) storage per cell across unlimited rides).
 * - Caps total records at [maxTowers] and prunes records older than [ttlMs].
 * - Writes atomically via temp-file swap only when flushed.
 */
class CellTowerStore(
    private val storageFile: File,
    private val maxTowers: Int = DEFAULT_MAX_TOWERS,
    private val ttlMs: Long = DEFAULT_TTL_MS,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val recordsByKey = LinkedHashMap<String, CellTowerRecord>()
    private var dirty = false
    private var lastSampledAtMs = 0L
    private var lastSampledLat = 0.0
    private var lastSampledLon = 0.0

    @Synchronized
    fun load(nowMs: Long = System.currentTimeMillis()) {
        recordsByKey.clear()
        if (!storageFile.exists()) return
        val parsed = runCatching {
            json.decodeFromString<CellTowerDiskPayload>(storageFile.readText())
        }.getOrNull() ?: return

        val cutoff = nowMs - ttlMs
        for (rec in parsed.records) {
            if (rec.lastSeenMs >= cutoff && rec.key.isNotBlank()) {
                recordsByKey[rec.key] = rec
            }
        }
        if (recordsByKey.size < parsed.records.size) {
            dirty = true
        }
        enforceBounds(nowMs)
    }

    /**
     * Records observed cells against the current high-confidence GPS location & nearest route stops.
     * Throttled so stationary waits do not churn updates or inflate counts.
     *
     * @return number of unique cell towers created or updated in this sample.
     */
    @Synchronized
    fun recordObservation(
        lat: Double,
        lon: Double,
        nearbyStopIds: List<String>,
        observedCells: List<ObservedCell>,
        nowMs: Long = System.currentTimeMillis(),
        force: Boolean = false,
        source: String = "gps",
    ): Int {
        if (observedCells.isEmpty() || (lat == 0.0 && lon == 0.0)) return 0
        if (!force && lastSampledAtMs > 0L) {
            val elapsedMs = nowMs - lastSampledAtMs
            val movedM = JourneyPositionEstimator.approxDistM(lastSampledLat, lastSampledLon, lat, lon)
            if (elapsedMs < MIN_TAG_INTERVAL_MS && movedM < MIN_TAG_MOVE_M) {
                return 0
            }
        }

        lastSampledAtMs = nowMs
        lastSampledLat = lat
        lastSampledLon = lon

        var updatedCount = 0
        val cleanSource = if (source == "audio_announcement" || source == "manual") source else "gps"
        val defaultSpread = if (cleanSource == "audio_announcement") 220.0 else 180.0
        for (cell in observedCells.take(MAX_CELLS_PER_SAMPLE)) {
            if (cell.key.isBlank()) continue
            val existing = recordsByKey[cell.key]
            if (existing == null) {
                recordsByKey[cell.key] = CellTowerRecord(
                    key = cell.key,
                    meanLat = lat,
                    meanLon = lon,
                    spreadRadiusM = defaultSpread,
                    sampleCount = 1,
                    lastSeenMs = nowMs,
                    stopIds = nearbyStopIds.distinct().take(MAX_STOP_ANCHORS_PER_TOWER),
                    pendingUpload = true,
                    source = cleanSource,
                )
            } else {
                val mergedStops = (existing.stopIds + nearbyStopIds)
                    .distinct()
                    .take(MAX_STOP_ANCHORS_PER_TOWER)
                if (cleanSource == "audio_announcement" && existing.source == "gps" && existing.sampleCount >= 3) {
                    recordsByKey[cell.key] = existing.copy(
                        sampleCount = (existing.sampleCount + 1).coerceAtMost(100_000),
                        lastSeenMs = nowMs,
                        stopIds = mergedStops,
                        pendingUpload = true,
                    )
                } else {
                    // Bounded running average (window caps at 30 so recent observations stay responsive)
                    val effN = min(existing.sampleCount, 30).toDouble()
                    val newLat = (existing.meanLat * effN + lat) / (effN + 1.0)
                    val newLon = (existing.meanLon * effN + lon) / (effN + 1.0)
                    val obsDistFromCentroid = JourneyPositionEstimator.approxDistM(
                        existing.meanLat,
                        existing.meanLon,
                        lat,
                        lon,
                    )
                    val maxSpread = if (cleanSource == "audio_announcement") 400.0 else MAX_TOWER_SPREAD_M
                    val newSpread = ((existing.spreadRadiusM * effN + max(120.0, obsDistFromCentroid)) / (effN + 1.0))
                        .coerceIn(120.0, maxSpread)
                    val nextSource = if (existing.source == "gps" || cleanSource == "gps") "gps" else cleanSource

                    recordsByKey[cell.key] = existing.copy(
                        meanLat = newLat,
                        meanLon = newLon,
                        spreadRadiusM = newSpread,
                        sampleCount = (existing.sampleCount + 1).coerceAtMost(100_000),
                        lastSeenMs = nowMs,
                        stopIds = mergedStops,
                        pendingUpload = true,
                        source = nextSource,
                    )
                }
            }
            updatedCount += 1
        }

        if (updatedCount > 0) {
            dirty = true
            enforceBounds(nowMs)
        }
        return updatedCount
    }

    /**
     * Estimates route distance from observed cell towers by matching against learned towers
     * along [routeStops], favoring matches consistent with [currentDistHintM].
     */
    @Synchronized
    fun estimateRoutePosition(
        observedCells: List<ObservedCell>,
        routeStops: List<JourneyStopDto>,
        currentDistHintM: Double,
    ): CellLocalizationMatch? {
        if (observedCells.isEmpty() || routeStops.isEmpty()) return null

        val routeStopById = routeStops.associateBy { it.stopId }
        var weightedSum = 0.0
        var totalWeight = 0.0
        var weightedSpread = 0.0
        var matchCount = 0

        for (cell in observedCells) {
            val rec = recordsByKey[cell.key] ?: continue
            // Match either directly by shared stop IDs or by spatial proximity to route stops
            val matchingStopDists = mutableListOf<Double>()
            for (sid in rec.stopIds) {
                routeStopById[sid]?.let { matchingStopDists.add(it.distanceFromOriginM) }
            }
            if (matchingStopDists.isEmpty()) {
                var nearestDist = Double.POSITIVE_INFINITY
                var nearestAlongM = -1.0
                for (stop in routeStops) {
                    if (stop.lat == 0.0 && stop.lon == 0.0) continue
                    val d = JourneyPositionEstimator.approxDistM(rec.meanLat, rec.meanLon, stop.lat, stop.lon)
                    if (d < nearestDist) {
                        nearestDist = d
                        nearestAlongM = stop.distanceFromOriginM
                    }
                }
                if (nearestAlongM >= 0.0 && nearestDist <= MAX_TOWER_MATCH_RADIUS_M) {
                    matchingStopDists.add(nearestAlongM)
                }
            }
            if (matchingStopDists.isEmpty()) continue

            // Pick candidate distance closest to current progress (slightly biased forward)
            val bestDistM = matchingStopDists.minByOrNull { cand ->
                val diff = cand - currentDistHintM
                if (diff < -150.0) kotlin.math.abs(diff) * 2.5 else kotlin.math.abs(diff)
            } ?: continue

            val signalFactor = ((cell.dbm + 120).coerceIn(10, 75)) / 75.0
            val regBoost = if (cell.isRegistered) 2.2 else 1.0
            val precisionWeight = (500.0 / rec.spreadRadiusM.coerceAtLeast(150.0)).coerceIn(0.25, 2.0)
            val w = signalFactor * regBoost * precisionWeight

            weightedSum += bestDistM * w
            weightedSpread += rec.spreadRadiusM * w
            totalWeight += w
            matchCount += 1
        }

        if (totalWeight <= 0.0 || matchCount == 0) return null
        return CellLocalizationMatch(
            estimatedDistM = weightedSum / totalWeight,
            spreadM = weightedSpread / totalWeight,
            matchedTowerCount = matchCount,
        )
    }

    /**
     * Estimates raw (lat, lon) from currently observed cell towers using stored centroids.
     */
    @Synchronized
    fun estimateLatLon(observedCells: List<ObservedCell>): Pair<Double, Double>? {
        if (observedCells.isEmpty() || recordsByKey.isEmpty()) return null
        var weightedLat = 0.0
        var weightedLon = 0.0
        var totalWeight = 0.0
        for (cell in observedCells) {
            val rec = recordsByKey[cell.key] ?: continue
            if (rec.meanLat == 0.0 && rec.meanLon == 0.0) continue
            val signalFactor = ((cell.dbm + 120).coerceIn(10, 75)) / 75.0
            val regBoost = if (cell.isRegistered) 2.2 else 1.0
            val precisionWeight = (500.0 / rec.spreadRadiusM.coerceAtLeast(150.0)).coerceIn(0.25, 2.0)
            val w = signalFactor * regBoost * precisionWeight
            weightedLat += rec.meanLat * w
            weightedLon += rec.meanLon * w
            totalWeight += w
        }
        if (totalWeight <= 0.0) return null
        return (weightedLat / totalWeight) to (weightedLon / totalWeight)
    }

    /**
     * Merges crowdsourced towers downloaded for the active route.
     * Downloaded entries keep pendingUpload = false so they are not echoed back to the server.
     */
    @Synchronized
    fun mergeDownloadedRecords(
        downloaded: List<CellTowerRecord>,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        if (downloaded.isEmpty()) return 0
        var addedOrUpdated = 0
        for (remote in downloaded) {
            if (remote.key.isBlank()) continue
            val existing = recordsByKey[remote.key]
            if (existing == null) {
                recordsByKey[remote.key] = remote.copy(
                    lastSeenMs = nowMs,
                    stopIds = remote.stopIds.distinct().take(MAX_STOP_ANCHORS_PER_TOWER),
                    pendingUpload = false,
                )
                addedOrUpdated += 1
            } else if (!existing.pendingUpload) {
                // Keep fresher crowdsourced centroid if user hasn't locally observed changes waiting for upload
                val mergedStops = (existing.stopIds + remote.stopIds)
                    .distinct()
                    .take(MAX_STOP_ANCHORS_PER_TOWER)
                recordsByKey[remote.key] = remote.copy(
                    lastSeenMs = nowMs,
                    stopIds = mergedStops,
                    pendingUpload = false,
                )
                addedOrUpdated += 1
            } else {
                val mergedStops = (existing.stopIds + remote.stopIds)
                    .distinct()
                    .take(MAX_STOP_ANCHORS_PER_TOWER)
                recordsByKey[remote.key] = existing.copy(stopIds = mergedStops)
            }
        }
        if (addedOrUpdated > 0) {
            dirty = true
            enforceBounds(nowMs)
        }
        return addedOrUpdated
    }

    @Synchronized
    fun recordsPendingUpload(limit: Int = 200): List<CellTowerRecord> {
        return recordsByKey.values
            .filter { it.pendingUpload }
            .sortedByDescending { it.lastSeenMs }
            .take(limit)
    }

    @Synchronized
    fun markUploaded(keys: Collection<String>) {
        if (keys.isEmpty()) return
        var changed = false
        for (k in keys) {
            val rec = recordsByKey[k] ?: continue
            if (rec.pendingUpload) {
                recordsByKey[k] = rec.copy(pendingUpload = false)
                changed = true
            }
        }
        if (changed) dirty = true
    }

    @Synchronized
    fun flushIfDirty(nowMs: Long = System.currentTimeMillis()) {
        if (!dirty) return
        enforceBounds(nowMs)
        runCatching {
            storageFile.parentFile?.mkdirs()
            val payload = CellTowerDiskPayload(
                version = 1,
                records = recordsByKey.values.toList(),
            )
            val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tempFile.writeText(json.encodeToString(payload))
            if (!tempFile.renameTo(storageFile)) {
                storageFile.writeText(tempFile.readText())
                tempFile.delete()
            }
            dirty = false
        }
    }

    @Synchronized
    fun clear() {
        recordsByKey.clear()
        dirty = false
        lastSampledAtMs = 0L
        runCatching {
            if (storageFile.exists()) storageFile.delete()
        }
    }

    @Synchronized
    fun stats(): CellStoreStats {
        val bytes = if (storageFile.exists()) storageFile.length() else 0L
        return CellStoreStats(
            towerCount = recordsByKey.size,
            sizeBytes = bytes,
        )
    }

    private fun enforceBounds(nowMs: Long) {
        val cutoff = nowMs - ttlMs
        val iter = recordsByKey.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().value.lastSeenMs < cutoff) {
                iter.remove()
            }
        }
        if (recordsByKey.size <= maxTowers) return

        // Evict least-recently-used / lowest-sample entries down to maxTowers
        val toRemoveCount = recordsByKey.size - maxTowers
        val victims = recordsByKey.values
            .sortedWith(compareBy<CellTowerRecord> { it.lastSeenMs }.thenBy { it.sampleCount })
            .take(toRemoveCount)
        for (v in victims) {
            recordsByKey.remove(v.key)
        }
    }

    companion object {
        const val DEFAULT_MAX_TOWERS = 2_000
        const val DEFAULT_TTL_MS = 120L * 24 * 60 * 60 * 1000L // 120 days
        private const val MIN_TAG_INTERVAL_MS = 10_000L
        private const val MIN_TAG_MOVE_M = 90.0
        private const val MAX_CELLS_PER_SAMPLE = 4
        private const val MAX_STOP_ANCHORS_PER_TOWER = 6
        private const val MAX_TOWER_SPREAD_M = 2_500.0
        private const val MAX_TOWER_MATCH_RADIUS_M = 1_200.0
    }
}

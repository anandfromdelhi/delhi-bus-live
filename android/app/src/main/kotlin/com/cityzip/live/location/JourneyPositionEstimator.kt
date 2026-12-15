package com.cityzip.live.location

import com.cityzip.live.model.JourneyPolylinePointDto
import com.cityzip.live.model.JourneyPositionSource
import com.cityzip.live.model.JourneyStopDto
import com.cityzip.live.model.TransitMode
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class JourneyEstimateSnapshot(
    val estimatedDistM: Double = 0.0,
    val totalDistM: Double = 0.0,
    val estimatedSpeedMps: Double = 0.0,
    val currentStopIndex: Int = 0,
    val nextStopIndex: Int = 1,
    val stopsLeftToDestination: Int = 0,
    val distToNextStopM: Double = 0.0,
    val distToDestM: Double = 0.0,
    val etaToNextStopSec: Int = 0,
    val etaToDestSec: Int = 0,
    val source: JourneyPositionSource = JourneyPositionSource.UNAVAILABLE,
    val isPositionLost: Boolean = false,
    val hasArrivedAtDestination: Boolean = false,
    val snappedLat: Double? = null,
    val snappedLon: Double? = null,
    val isDelayed: Boolean = false,
    val delayReason: String = "",
    val activeDoorSide: String? = null,
    val gpsSpeedMps: Float? = null,
)

/**
 * Pure-Kotlin 1D route-snapped position estimator for bus journeys.
 *
 * Combines high-accuracy GPS polyline projection, alpha-beta velocity smoothing,
 * dead-reckoning between fixes, cell-tower fallback localization, and a 20-second
 * grace window before reporting signal loss.
 */
class JourneyPositionEstimator(
    private val graceLossTimeoutMs: Long = DEFAULT_LOSS_GRACE_MS,
) {
    private var stops: List<JourneyStopDto> = emptyList()
    private var polyline: List<JourneyPolylinePointDto> = emptyList()
    private var totalDistM: Double = 0.0
    private var transitMode: TransitMode = TransitMode.BUS

    private var startedAtMs: Long = 0L
    private var lastTickMs: Long = 0L
    private var lastGpsFixMs: Long = 0L
    private var lastCellFixMs: Long = 0L
    private var lastAudioFixMs: Long = 0L
    private var lastDelaySignalMs: Long = 0L
    private var delayReasonText: String = ""
    private var hasAnyFix: Boolean = false

    private var estimatedDistM: Double = 0.0
    private var estimatedSpeedMps: Double = DEFAULT_BUS_SPEED_MPS
    private var lastRawGpsLat: Double? = null
    private var lastRawGpsLon: Double? = null
    private var snappedLat: Double? = null
    private var snappedLon: Double? = null
    private var backwardDriftCount: Int = 0
    private val observedDoorSideByIndex = HashMap<Int, String>()

    fun reset(
        stops: List<JourneyStopDto>,
        polyline: List<JourneyPolylinePointDto>,
        nowMs: Long = System.currentTimeMillis(),
        transitMode: TransitMode = TransitMode.BUS,
    ) {
        this.stops = stops
        this.transitMode = transitMode
        this.polyline = if (polyline.size >= 2) {
            polyline
        } else {
            stops.filter { it.lat != 0.0 || it.lon != 0.0 }.map {
                JourneyPolylinePointDto(it.lat, it.lon, it.distanceFromOriginM)
            }
        }
        this.totalDistM = max(
            stops.lastOrNull()?.distanceFromOriginM ?: 0.0,
            this.polyline.lastOrNull()?.distM ?: 0.0,
        )
        this.startedAtMs = nowMs
        this.lastTickMs = nowMs
        this.lastGpsFixMs = 0L
        this.lastCellFixMs = 0L
        this.lastAudioFixMs = 0L
        this.lastDelaySignalMs = 0L
        this.delayReasonText = ""
        this.hasAnyFix = false
        this.estimatedDistM = 0.0
        this.estimatedSpeedMps = if (transitMode == TransitMode.METRO) DEFAULT_METRO_SPEED_MPS else DEFAULT_BUS_SPEED_MPS
        this.lastRawGpsLat = null
        this.lastRawGpsLon = null
        this.snappedLat = stops.firstOrNull()?.lat?.takeIf { it != 0.0 }
        this.snappedLon = stops.firstOrNull()?.lon?.takeIf { it != 0.0 }
        this.backwardDriftCount = 0
        this.observedDoorSideByIndex.clear()
    }

    /**
     * Updates the active route's stops and polyline (e.g. extending or shortening the last stop on the
     * same route) while preserving the commuter's current along-route distance and fix state.
     */
    fun updateRoutePreservingProgress(
        stops: List<JourneyStopDto>,
        polyline: List<JourneyPolylinePointDto>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        this.stops = stops
        this.polyline = if (polyline.size >= 2) {
            polyline
        } else {
            stops.filter { it.lat != 0.0 || it.lon != 0.0 }.map {
                JourneyPolylinePointDto(it.lat, it.lon, it.distanceFromOriginM)
            }
        }
        this.totalDistM = max(
            stops.lastOrNull()?.distanceFromOriginM ?: 0.0,
            this.polyline.lastOrNull()?.distM ?: 0.0,
        )
        this.estimatedDistM = this.estimatedDistM.coerceIn(0.0, this.totalDistM)
        this.lastTickMs = nowMs
        this.backwardDriftCount = 0
        interpolateLatLonAtDist(this.estimatedDistM)?.let { (lat, lon) ->
            this.snappedLat = lat
            this.snappedLon = lon
        }
    }

    /**
     * Ingests a raw GPS update, rejects outliers/off-route spikes, snaps onto the
     * route polyline, and smoothly updates distance and speed.
     *
     * @return true if the fix was accepted as high-confidence for route tracking & cell tagging.
     */
    fun onGpsSample(
        lat: Double,
        lon: Double,
        accuracyM: Float,
        reportedSpeedMps: Float?,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (stops.isEmpty()) return false
        if (accuracyM > MAX_ACCEPTED_ACCURACY_M) {
            val cellRecent = lastCellFixMs > 0L && (nowMs - lastCellFixMs) <= 12_000L
            if (cellRecent || (lastGpsFixMs > 0L && (nowMs - lastGpsFixMs) < graceLossTimeoutMs) || accuracyM > 150f) {
                return false
            }
        }

        val maxSpeedMps = if (transitMode == TransitMode.METRO) MAX_METRO_SPEED_MPS else MAX_BUS_SPEED_MPS
        val maxPlausibleMps = if (transitMode == TransitMode.METRO) MAX_METRO_PLAUSIBLE_SPEED_MPS else MAX_PLAUSIBLE_SPEED_MPS
        val maxOffRouteM = if (transitMode == TransitMode.METRO) MAX_METRO_OFF_ROUTE_M else MAX_OFF_ROUTE_M

        val prevLat = lastRawGpsLat
        val prevLon = lastRawGpsLon
        if (prevLat != null && prevLon != null && lastGpsFixMs > 0L) {
            val dtSec = (nowMs - lastGpsFixMs) / 1000.0
            if (dtSec in 0.4..15.0) {
                val jumpM = approxDistM(prevLat, prevLon, lat, lon)
                if (jumpM / dtSec > maxPlausibleMps) {
                    return false
                }
            }
        }

        val proj = projectToRoute(lat, lon)
        if (proj != null && proj.perpDistM > maxOffRouteM) {
            return false
        }

        lastRawGpsLat = lat
        lastRawGpsLon = lon
        val targetDistM = (proj?.alongDistM ?: estimatedDistM).coerceIn(0.0, totalDistM)

        if (!hasAnyFix || lastGpsFixMs == 0L) {
            estimatedDistM = max(estimatedDistM, targetDistM)
            if (reportedSpeedMps != null && reportedSpeedMps in 0.5f..maxSpeedMps.toFloat()) {
                estimatedSpeedMps = reportedSpeedMps.toDouble()
            }
        } else {
            val dtSec = ((nowMs - lastGpsFixMs) / 1000.0).coerceAtLeast(0.5)
            val deltaM = targetDistM - estimatedDistM
            val correctedTarget = if (deltaM < -BACKWARD_JITTER_TOLERANCE_M) {
                backwardDriftCount += 1
                if (backwardDriftCount >= 3) {
                    backwardDriftCount = 0
                    targetDistM
                } else {
                    estimatedDistM
                }
            } else {
                backwardDriftCount = 0
                max(estimatedDistM, targetDistM)
            }

            val accFactor = (1.0 - (accuracyM / 120.0)).coerceIn(0.35, 0.85)
            val perpFactor = if (proj != null) (1.0 - (proj.perpDistM / 250.0)).coerceIn(0.5, 1.0) else 0.7
            val alpha = (accFactor * perpFactor).coerceIn(0.30, 0.80)

            val prevEst = estimatedDistM
            estimatedDistM = (prevEst + alpha * (correctedTarget - prevEst)).coerceIn(0.0, totalDistM)

            val impliedSpeed = ((correctedTarget - prevEst) / dtSec).coerceIn(0.0, maxSpeedMps)
            val measuredSpeed = if (reportedSpeedMps != null && reportedSpeedMps >= 0f) {
                reportedSpeedMps.toDouble().coerceIn(0.0, maxSpeedMps)
            } else {
                impliedSpeed
            }
            estimatedSpeedMps = (0.55 * estimatedSpeedMps + 0.45 * (0.6 * measuredSpeed + 0.4 * impliedSpeed))
                .coerceIn(0.0, maxSpeedMps)
        }

        snappedLat = proj?.snappedLat ?: lat
        snappedLon = proj?.snappedLon ?: lon
        lastGpsFixMs = nowMs
        lastDelaySignalMs = 0L
        delayReasonText = ""
        hasAnyFix = true
        lastTickMs = nowMs
        return accuracyM <= 60f && (proj == null || proj.perpDistM <= 150.0)
    }

    /**
     * Ingests a Metro announcement detection (approaching/arrived station, door side, or delay).
     */
    fun onAudioAnnouncementEstimate(
        stopIndex: Int,
        isApproaching: Boolean,
        doorSide: String? = null,
        isDelay: Boolean = false,
        delayReason: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (stops.isEmpty()) return
        if (isDelay) {
            lastDelaySignalMs = nowMs
            delayReasonText = delayReason.ifBlank { "Announcement reported delay" }
            lastAudioFixMs = nowMs
            hasAnyFix = true
            lastTickMs = nowMs
            return
        }

        val clampedIdx = stopIndex.coerceIn(0, stops.lastIndex)
        if (!doorSide.isNullOrBlank()) {
            observedDoorSideByIndex[clampedIdx] = doorSide.uppercase()
        }
        val targetStopDist = stops[clampedIdx].distanceFromOriginM
        val prevStopDist = stops.getOrNull((clampedIdx - 1).coerceAtLeast(0))?.distanceFromOriginM ?: 0.0
        val desiredDist = if (isApproaching) {
            max(prevStopDist, targetStopDist - AUDIO_APPROACH_OFFSET_M)
        } else {
            targetStopDist
        }.coerceIn(0.0, totalDistM)

        if (desiredDist >= estimatedDistM - BACKWARD_JITTER_TOLERANCE_M) {
            estimatedDistM = max(estimatedDistM, desiredDist)
        }
        if (transitMode == TransitMode.METRO) {
            estimatedSpeedMps = max(estimatedSpeedMps, DEFAULT_METRO_SPEED_MPS)
        }
        interpolateLatLonAtDist(estimatedDistM)?.let { (lat, lon) ->
            snappedLat = lat
            snappedLon = lon
        }
        lastDelaySignalMs = 0L
        delayReasonText = ""
        lastAudioFixMs = nowMs
        hasAnyFix = true
        lastTickMs = nowMs
    }

    /**
     * Ingests a route-distance estimate derived from learned cell towers.
     * Ignored when fresh GPS fixes are arriving; takes over seamlessly when GPS is absent.
     */
    fun onCellTowerEstimate(
        cellDistM: Double,
        spreadM: Double,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (stops.isEmpty()) return
        val clamped = cellDistM.coerceIn(0.0, totalDistM)

        // Fresh GPS always takes priority over coarser cell-tower estimates
        val gpsAgeMs = if (lastGpsFixMs > 0L) nowMs - lastGpsFixMs else Long.MAX_VALUE
        if (gpsAgeMs < CELL_TAKEOVER_AFTER_GPS_AGE_MS) {
            lastCellFixMs = nowMs
            return
        }

        if (!hasAnyFix) {
            estimatedDistM = clamped
            estimatedSpeedMps = if (transitMode == TransitMode.METRO) DEFAULT_METRO_SPEED_MPS else DEFAULT_BUS_SPEED_MPS
        } else {
            val delta = clamped - estimatedDistM
            // Respect forward progression; avoid big backward jumps from macro cells
            if (delta >= -120.0) {
                val target = max(estimatedDistM, clamped)
                val confidence = (1.0 - (spreadM / 1800.0)).coerceIn(0.20, 0.55)
                estimatedDistM = (estimatedDistM + confidence * (target - estimatedDistM))
                    .coerceIn(0.0, totalDistM)
            }
        }

        interpolateLatLonAtDist(estimatedDistM)?.let { (lat, lon) ->
            snappedLat = lat
            snappedLon = lon
        }
        lastDelaySignalMs = 0L
        delayReasonText = ""
        lastCellFixMs = nowMs
        hasAnyFix = true
        lastTickMs = nowMs
    }

    /** Advances dead-reckoning and evaluates current stop, ETA, source, and loss state. */
    fun tick(
        nowMs: Long = System.currentTimeMillis(),
        isSystemLocationEnabled: Boolean = true,
        cellFetchCompleted: Boolean = true,
        hasRouteCellCoverage: Boolean = false,
    ): JourneyEstimateSnapshot {
        if (stops.isEmpty()) return JourneyEstimateSnapshot()

        val dtSec = ((nowMs - lastTickMs).coerceIn(0L, 5_000L)) / 1000.0
        lastTickMs = nowMs

        val lastAnyFixMs = max(lastGpsFixMs, max(lastCellFixMs, lastAudioFixMs))
        val timeSinceAnyFixMs = if (lastAnyFixMs > 0L) nowMs - lastAnyFixMs else Long.MAX_VALUE
        val timeSinceStartMs = (nowMs - startedAtMs).coerceAtLeast(0L)

        val gpsAgeMs = if (lastGpsFixMs > 0L) nowMs - lastGpsFixMs else Long.MAX_VALUE
        val cellAgeMs = if (lastCellFixMs > 0L) nowMs - lastCellFixMs else Long.MAX_VALUE
        val audioAgeMs = if (lastAudioFixMs > 0L) nowMs - lastAudioFixMs else Long.MAX_VALUE

        val gpsFresh = gpsAgeMs <= 8_000L
        val audioFresh = !gpsFresh && audioAgeMs <= 18_000L
        val cellFresh = !gpsFresh && !audioFresh && cellAgeMs <= 12_000L

        val effectiveLossGraceMs = if (transitMode == TransitMode.METRO && hasAnyFix) {
            max(graceLossTimeoutMs, METRO_TUNNEL_GRACE_MS)
        } else {
            graceLossTimeoutMs
        }

        val isLost = when {
            !isSystemLocationEnabled && !cellFresh && !audioFresh -> {
                if (!hasAnyFix) {
                    (cellFetchCompleted && !hasRouteCellCoverage) || timeSinceStartMs >= effectiveLossGraceMs
                } else {
                    timeSinceAnyFixMs >= effectiveLossGraceMs
                }
            }
            !hasAnyFix -> timeSinceStartMs >= effectiveLossGraceMs
            else -> timeSinceAnyFixMs >= effectiveLossGraceMs
        }

        val explicitDelayActive = lastDelaySignalMs > 0L && (nowMs - lastDelaySignalMs) <= DELAY_SIGNAL_TTL_MS
        val tunnelDwellDelay = transitMode == TransitMode.METRO &&
            hasAnyFix &&
            !gpsFresh &&
            !cellFresh &&
            timeSinceAnyFixMs >= TUNNEL_DELAY_THRESHOLD_MS
        val isDelayed = explicitDelayActive || tunnelDwellDelay

        val maxSpeedMps = if (transitMode == TransitMode.METRO) MAX_METRO_SPEED_MPS else MAX_BUS_SPEED_MPS
        if (!isLost && !isDelayed && hasAnyFix && dtSec > 0.0 && estimatedDistM < totalDistM) {
            // Gentle speed decay when coasting without fresh updates
            val coastDecay = if (timeSinceAnyFixMs > 8_000L) {
                exp(-0.18 * ((timeSinceAnyFixMs - 8_000L) / 1000.0))
            } else {
                1.0
            }
            val effectiveSpeed = (estimatedSpeedMps * coastDecay).coerceIn(0.0, maxSpeedMps)
            if (timeSinceAnyFixMs > 0L && !gpsFresh) {
                var nextDist = (estimatedDistM + effectiveSpeed * dtSec).coerceIn(0.0, totalDistM)
                if (transitMode == TransitMode.METRO && !cellFresh && !audioFresh) {
                    // Tunnel Delay Guard: never dead-reckon past 85% into the next station without a signal/audio lock
                    val capDist = metroDeadReckoningCapM()
                    if (capDist != null) {
                        nextDist = min(nextDist, max(estimatedDistM, capDist))
                    }
                }
                estimatedDistM = nextDist
                interpolateLatLonAtDist(estimatedDistM)?.let { (lat, lon) ->
                    snappedLat = lat
                    snappedLon = lon
                }
            }
        }

        val source = when {
            isLost || !hasAnyFix -> JourneyPositionSource.UNAVAILABLE
            gpsFresh -> JourneyPositionSource.GPS
            audioFresh -> JourneyPositionSource.AUDIO_ANNOUNCEMENT
            cellFresh -> JourneyPositionSource.CELL_TOWER
            else -> JourneyPositionSource.DEAD_RECKONING
        }

        return buildSnapshot(
            source = source,
            isLost = isLost,
            isDelayed = isDelayed,
            delayReason = if (explicitDelayActive) delayReasonText else if (tunnelDwellDelay) "Extended tunnel dwell" else "",
        )
    }

    private fun metroDeadReckoningCapM(): Double? {
        if (stops.size < 2) return null
        var curIdx = 0
        for (i in stops.indices) {
            if (stops[i].distanceFromOriginM <= estimatedDistM + STOP_PASSED_TOLERANCE_M) {
                curIdx = i
            } else {
                break
            }
        }
        val nextIdx = (curIdx + 1).coerceAtMost(stops.lastIndex)
        if (nextIdx <= curIdx) return null
        val startM = stops[curIdx].distanceFromOriginM
        val endM = stops[nextIdx].distanceFromOriginM
        val span = (endM - startM).coerceAtLeast(0.0)
        return startM + span * 0.85
    }

    private fun buildSnapshot(
        source: JourneyPositionSource,
        isLost: Boolean,
        isDelayed: Boolean = false,
        delayReason: String = "",
    ): JourneyEstimateSnapshot {
        val lastIdx = stops.lastIndex
        var currentIdx = 0
        for (i in stops.indices) {
            if (stops[i].distanceFromOriginM <= estimatedDistM + STOP_PASSED_TOLERANCE_M) {
                currentIdx = i
            } else {
                break
            }
        }
        val arrived = estimatedDistM >= (totalDistM - DESTINATION_ARRIVAL_RADIUS_M) && totalDistM > 0.0
        val nextIdx = if (arrived) lastIdx else (currentIdx + 1).coerceAtMost(lastIdx)
        val stopsLeft = if (arrived) 0 else (lastIdx - currentIdx).coerceAtLeast(0)

        val distToNextM = (stops[nextIdx].distanceFromOriginM - estimatedDistM).coerceAtLeast(0.0)
        val distToDestM = (totalDistM - estimatedDistM).coerceAtLeast(0.0)

        val etaSpeedMps = estimatedSpeedMps.coerceAtLeast(MIN_ETA_SPEED_MPS)
        val etaNextSec = if (arrived) 0 else (distToNextM / etaSpeedMps).toInt().coerceAtLeast(0)
        val etaDestSec = if (arrived) 0 else (distToDestM / etaSpeedMps).toInt().coerceAtLeast(0)
        val doorSide = observedDoorSideByIndex[nextIdx] ?: stops.getOrNull(nextIdx)?.doorSide

        return JourneyEstimateSnapshot(
            estimatedDistM = estimatedDistM,
            totalDistM = totalDistM,
            estimatedSpeedMps = estimatedSpeedMps,
            currentStopIndex = currentIdx,
            nextStopIndex = nextIdx,
            stopsLeftToDestination = stopsLeft,
            distToNextStopM = distToNextM,
            distToDestM = distToDestM,
            etaToNextStopSec = etaNextSec,
            etaToDestSec = etaDestSec,
            source = source,
            isPositionLost = isLost,
            hasArrivedAtDestination = arrived,
            snappedLat = snappedLat,
            snappedLon = snappedLon,
            isDelayed = isDelayed,
            delayReason = delayReason,
            activeDoorSide = doorSide,
        )
    }

    private data class RouteProjection(
        val alongDistM: Double,
        val perpDistM: Double,
        val snappedLat: Double,
        val snappedLon: Double,
    )

    private fun projectToRoute(lat: Double, lon: Double): RouteProjection? {
        if (polyline.size < 2) return null
        val px = lon * METERS_PER_DEG_LON_DELHI
        val py = lat * METERS_PER_DEG_LAT

        var bestDistSq = Double.POSITIVE_INFINITY
        var bestAlongM = 0.0
        var bestLat = lat
        var bestLon = lon

        for (i in 0 until polyline.size - 1) {
            val p0 = polyline[i]
            val p1 = polyline[i + 1]
            val ax = p0.lon * METERS_PER_DEG_LON_DELHI
            val ay = p0.lat * METERS_PER_DEG_LAT
            val abx = p1.lon * METERS_PER_DEG_LON_DELHI - ax
            val aby = p1.lat * METERS_PER_DEG_LAT - ay
            val abLenSq = abx * abx + aby * aby
            val t = if (abLenSq <= 1e-6) {
                0.0
            } else {
                (((px - ax) * abx + (py - ay) * aby) / abLenSq).coerceIn(0.0, 1.0)
            }
            val cx = ax + t * abx
            val cy = ay + t * aby
            val dx = px - cx
            val dy = py - cy
            val dSq = dx * dx + dy * dy
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                bestAlongM = p0.distM + t * (p1.distM - p0.distM)
                bestLat = p0.lat + t * (p1.lat - p0.lat)
                bestLon = p0.lon + t * (p1.lon - p0.lon)
            }
        }
        return RouteProjection(
            alongDistM = bestAlongM,
            perpDistM = kotlin.math.sqrt(bestDistSq),
            snappedLat = bestLat,
            snappedLon = bestLon,
        )
    }

    private fun interpolateLatLonAtDist(targetDistM: Double): Pair<Double, Double>? {
        if (polyline.isEmpty()) return null
        if (targetDistM <= polyline.first().distM) {
            return polyline.first().lat to polyline.first().lon
        }
        if (targetDistM >= polyline.last().distM) {
            return polyline.last().lat to polyline.last().lon
        }
        for (i in 0 until polyline.size - 1) {
            val p0 = polyline[i]
            val p1 = polyline[i + 1]
            if (targetDistM in p0.distM..p1.distM) {
                val span = p1.distM - p0.distM
                val t = if (span > 1e-4) (targetDistM - p0.distM) / span else 0.0
                return (p0.lat + t * (p1.lat - p0.lat)) to (p0.lon + t * (p1.lon - p0.lon))
            }
        }
        return null
    }

    companion object {
        const val DEFAULT_LOSS_GRACE_MS = 20_000L
        private const val CELL_TAKEOVER_AFTER_GPS_AGE_MS = 7_000L
        private const val MAX_ACCEPTED_ACCURACY_M = 95f
        private const val MAX_OFF_ROUTE_M = 200.0
        private const val MAX_PLAUSIBLE_SPEED_MPS = 26.0
        private const val MAX_METRO_PLAUSIBLE_SPEED_MPS = 36.0
        private const val MAX_BUS_SPEED_MPS = 18.0
        private const val MAX_METRO_SPEED_MPS = 25.0
        private const val DEFAULT_BUS_SPEED_MPS = 5.5
        private const val DEFAULT_METRO_SPEED_MPS = 11.0
        private const val MAX_METRO_OFF_ROUTE_M = 300.0
        private const val METRO_TUNNEL_GRACE_MS = 45_000L
        private const val TUNNEL_DELAY_THRESHOLD_MS = 110_000L
        private const val DELAY_SIGNAL_TTL_MS = 90_000L
        private const val AUDIO_APPROACH_OFFSET_M = 220.0
        private const val MIN_ETA_SPEED_MPS = 3.2
        private const val BACKWARD_JITTER_TOLERANCE_M = 35.0
        private const val STOP_PASSED_TOLERANCE_M = 40.0
        private const val DESTINATION_ARRIVAL_RADIUS_M = 55.0

        private const val METERS_PER_DEG_LAT = 111_132.92
        private val METERS_PER_DEG_LON_DELHI = 111_412.84 * cos(Math.toRadians(28.6139))

        fun approxDistM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dx = (lon2 - lon1) * METERS_PER_DEG_LON_DELHI
            val dy = (lat2 - lat1) * METERS_PER_DEG_LAT
            return hypot(dx, dy)
        }
    }
}

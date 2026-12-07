package com.delhibus.live.notifications

import com.delhibus.live.location.JourneyEstimateSnapshot
import com.delhibus.live.model.JourneyStopDto
import kotlin.math.ceil

sealed interface JourneyAlertEvent {
    data class StopApproachingTwoMin(
        val stopIndex: Int,
        val currentStopName: String,
        val nextStopName: String,
        val stopsLeftToDestination: Int,
        val minutesLeftToDest: Int,
        val distanceLeftToDestM: Double,
    ) : JourneyAlertEvent

    data class ThreeStopsBeforeDestination(
        val thirdLastStopName: String,
        val destinationName: String,
        val minutesLeft: Int,
        val distanceLeftM: Double,
    ) : JourneyAlertEvent

    data class TwoStopsBeforeDestination(
        val nextStopName: String,
        val destinationName: String,
        val minutesLeft: Int,
        val distanceLeftM: Double,
    ) : JourneyAlertEvent

    data class OneStopBeforeDestination(
        val destinationName: String,
        val minutesLeft: Int,
        val distanceLeftM: Double,
    ) : JourneyAlertEvent

    data class CustomStopApproaching(
        val stopIndex: Int,
        val stopName: String,
        val minutesLeft: Int,
        val distanceLeftM: Double,
    ) : JourneyAlertEvent
}

/**
 * Evaluates journey progress snapshots and emits deduplicated tray alert events:
 * - 2 minutes before reaching an earlier intermediate bus stop.
 * - Just before reaching the 3rd last stop, 2nd last stop, and final destination stop.
 * - Approaching any user-selected custom stop alert.
 */
class JourneyAlertEvaluator {
    private val alertedTwoMinStopIndices = mutableSetOf<Int>()
    private val alertedCustomStopIndices = mutableSetOf<Int>()
    private var alertedThreeStopsBeforeDest = false
    private var alertedTwoStopsBeforeDest = false
    private var alertedOneStopBeforeDest = false

    fun reset() {
        alertedTwoMinStopIndices.clear()
        alertedCustomStopIndices.clear()
        alertedThreeStopsBeforeDest = false
        alertedTwoStopsBeforeDest = false
        alertedOneStopBeforeDest = false
    }

    fun evaluate(
        snapshot: JourneyEstimateSnapshot,
        stops: List<JourneyStopDto>,
        customAlertStopIndices: Set<Int> = emptySet(),
    ): List<JourneyAlertEvent> {
        if (stops.size < 2 || snapshot.isPositionLost || snapshot.hasArrivedAtDestination) {
            return emptyList()
        }

        val events = mutableListOf<JourneyAlertEvent>()
        val currentStop = stops.getOrNull(snapshot.currentStopIndex) ?: stops.first()
        val nextStop = stops.getOrNull(snapshot.nextStopIndex) ?: stops.last()
        val destStop = stops.last()
        val justBeforeNextStop = snapshot.etaToNextStopSec <= PRE_DEST_STOP_ALERT_SEC ||
            snapshot.distToNextStopM <= PRE_DEST_STOP_ALERT_DIST_M

        // Custom stop alerts selected by user on the journey screen
        val etaSpeed = snapshot.estimatedSpeedMps.coerceAtLeast(3.0)
        for (idx in customAlertStopIndices) {
            if (idx <= snapshot.currentStopIndex || idx >= stops.size || idx in alertedCustomStopIndices) {
                continue
            }
            val targetStop = stops[idx]
            val distToTargetM = (targetStop.distanceFromOriginM - snapshot.estimatedDistM).coerceAtLeast(0.0)
            val etaToTargetSec = (distToTargetM / etaSpeed).toInt()
            if (
                distToTargetM <= PRE_DEST_STOP_ALERT_DIST_M ||
                etaToTargetSec <= PRE_DEST_STOP_ALERT_SEC ||
                (snapshot.nextStopIndex == idx && justBeforeNextStop)
            ) {
                alertedCustomStopIndices.add(idx)
                val minsLeft = ceil(etaToTargetSec / 60.0).toInt().coerceAtLeast(1)
                events.add(
                    JourneyAlertEvent.CustomStopApproaching(
                        stopIndex = idx,
                        stopName = targetStop.name,
                        minutesLeft = minsLeft,
                        distanceLeftM = distToTargetM,
                    )
                )
            }
        }

        // Rule 1: 1 stop before destination (next stop IS the destination)
        if (snapshot.stopsLeftToDestination == 1 && !alertedOneStopBeforeDest) {
            alertedOneStopBeforeDest = true
            val minsLeft = ceil(snapshot.etaToDestSec / 60.0).toInt().coerceAtLeast(1)
            events.add(
                JourneyAlertEvent.OneStopBeforeDestination(
                    destinationName = destStop.name,
                    minutesLeft = minsLeft,
                    distanceLeftM = snapshot.distToDestM,
                )
            )
            return events
        }

        // Rule 2: Just before 2nd last stop (2 stops left)
        if (snapshot.stopsLeftToDestination == 2 && !alertedTwoStopsBeforeDest && justBeforeNextStop) {
            alertedTwoStopsBeforeDest = true
            val minsLeft = ceil(snapshot.etaToDestSec / 60.0).toInt().coerceAtLeast(1)
            events.add(
                JourneyAlertEvent.TwoStopsBeforeDestination(
                    nextStopName = nextStop.name,
                    destinationName = destStop.name,
                    minutesLeft = minsLeft,
                    distanceLeftM = snapshot.distToDestM,
                )
            )
            return events
        }

        // Rule 3: Just before 3rd last stop (3 stops left)
        if (snapshot.stopsLeftToDestination == 3 && !alertedThreeStopsBeforeDest && justBeforeNextStop) {
            alertedThreeStopsBeforeDest = true
            val minsLeft = ceil(snapshot.etaToDestSec / 60.0).toInt().coerceAtLeast(1)
            events.add(
                JourneyAlertEvent.ThreeStopsBeforeDestination(
                    thirdLastStopName = nextStop.name,
                    destinationName = destStop.name,
                    minutesLeft = minsLeft,
                    distanceLeftM = snapshot.distToDestM,
                )
            )
            return events
        }

        // Rule 4: 2 minutes before reaching an earlier intermediate stop (> 3 stops remain)
        if (
            snapshot.stopsLeftToDestination > 3 &&
            snapshot.etaToNextStopSec <= TWO_MINUTES_SEC &&
            snapshot.nextStopIndex !in alertedTwoMinStopIndices
        ) {
            alertedTwoMinStopIndices.add(snapshot.nextStopIndex)
            val minsLeftDest = ceil(snapshot.etaToDestSec / 60.0).toInt().coerceAtLeast(1)
            events.add(
                JourneyAlertEvent.StopApproachingTwoMin(
                    stopIndex = snapshot.nextStopIndex,
                    currentStopName = currentStop.name,
                    nextStopName = nextStop.name,
                    stopsLeftToDestination = snapshot.stopsLeftToDestination,
                    minutesLeftToDest = minsLeftDest,
                    distanceLeftToDestM = snapshot.distToDestM,
                )
            )
        }

        return events
    }

    companion object {
        private const val TWO_MINUTES_SEC = 120
        private const val PRE_DEST_STOP_ALERT_SEC = 120
        private const val PRE_DEST_STOP_ALERT_DIST_M = 500.0
    }
}

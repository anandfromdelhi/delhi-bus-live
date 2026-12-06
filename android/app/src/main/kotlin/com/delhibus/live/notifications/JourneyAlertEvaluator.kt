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
}

/**
 * Evaluates journey progress snapshots and emits deduplicated tray alert events:
 * - 2 minutes before reaching an intermediate bus stop.
 * - At the last 2 stops before reaching the destination (2 stops left and 1 stop left).
 */
class JourneyAlertEvaluator {
    private val alertedTwoMinStopIndices = mutableSetOf<Int>()
    private var alertedTwoStopsBeforeDest = false
    private var alertedOneStopBeforeDest = false

    fun reset() {
        alertedTwoMinStopIndices.clear()
        alertedTwoStopsBeforeDest = false
        alertedOneStopBeforeDest = false
    }

    fun evaluate(
        snapshot: JourneyEstimateSnapshot,
        stops: List<JourneyStopDto>,
    ): List<JourneyAlertEvent> {
        if (stops.size < 2 || snapshot.isPositionLost || snapshot.hasArrivedAtDestination) {
            return emptyList()
        }

        val events = mutableListOf<JourneyAlertEvent>()
        val currentStop = stops.getOrNull(snapshot.currentStopIndex) ?: stops.first()
        val nextStop = stops.getOrNull(snapshot.nextStopIndex) ?: stops.last()
        val destStop = stops.last()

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

        // Rule 2: 2 stops before destination
        if (snapshot.stopsLeftToDestination == 2 && !alertedTwoStopsBeforeDest) {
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

        // Rule 3: 2 minutes before reaching an upcoming intermediate stop (> 2 stops remain)
        if (
            snapshot.stopsLeftToDestination > 2 &&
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
    }
}

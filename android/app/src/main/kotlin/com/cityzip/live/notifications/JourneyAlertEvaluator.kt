package com.cityzip.live.notifications

import com.cityzip.live.location.JourneyEstimateSnapshot
import com.cityzip.live.model.JourneyPositionSource
import com.cityzip.live.model.JourneyStopDto
import com.cityzip.live.model.TransitMode
import kotlin.math.ceil

sealed interface JourneyAlertEvent {
    data class StopApproachingTwoMin(
        val stopIndex: Int,
        val currentStopName: String,
        val nextStopName: String,
        val stopsLeftToDestination: Int,
        val minutesLeftToDest: Int,
        val distanceLeftToDestM: Double,
        val doorSide: String? = null,
    ) : JourneyAlertEvent

    data class InterchangeApproaching(
        val stopIndex: Int,
        val stationName: String,
        val nextLineName: String,
        val isWalkTransfer: Boolean,
        val stopsLeftToDestination: Int,
        val minutesLeftToDest: Int,
        val distanceLeftM: Double,
        val doorSide: String? = null,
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
        val doorSide: String? = null,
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
    private val alertedInterchangeIndices = mutableSetOf<Int>()
    private val alertedCustomStopIndices = mutableSetOf<Int>()
    private var alertedThreeStopsBeforeDest = false
    private var alertedTwoStopsBeforeDest = false
    private var alertedOneStopBeforeDest = false

    fun reset() {
        alertedTwoMinStopIndices.clear()
        alertedInterchangeIndices.clear()
        alertedCustomStopIndices.clear()
        alertedThreeStopsBeforeDest = false
        alertedTwoStopsBeforeDest = false
        alertedOneStopBeforeDest = false
    }

    fun evaluate(
        snapshot: JourneyEstimateSnapshot,
        stops: List<JourneyStopDto>,
        customAlertStopIndices: Set<Int> = emptySet(),
        transitMode: TransitMode = TransitMode.BUS,
        preArrivalLeadSec: Int = 35,
    ): List<JourneyAlertEvent> {
        if (stops.size < 2 || snapshot.isPositionLost || snapshot.hasArrivedAtDestination) {
            return emptyList()
        }

        val events = mutableListOf<JourneyAlertEvent>()
        val currentStop = stops.getOrNull(snapshot.currentStopIndex) ?: stops.first()
        val nextStop = stops.getOrNull(snapshot.nextStopIndex) ?: stops.last()
        val destStop = stops.last()
        val effectiveLeadSec = if (transitMode == TransitMode.METRO) {
            preArrivalLeadSec.coerceIn(15, 90)
        } else {
            PRE_DEST_STOP_ALERT_SEC
        }
        val effectiveLeadDistM = if (transitMode == TransitMode.METRO) {
            METRO_PRE_ALERT_DIST_M
        } else {
            PRE_DEST_STOP_ALERT_DIST_M
        }
        val justBeforeNextStop = snapshot.etaToNextStopSec <= effectiveLeadSec ||
            snapshot.distToNextStopM <= effectiveLeadDistM ||
            (transitMode == TransitMode.METRO &&
                snapshot.source == JourneyPositionSource.AUDIO_ANNOUNCEMENT &&
                snapshot.distToNextStopM <= 450.0)
        val resolvedDoorSide = snapshot.activeDoorSide ?: nextStop.doorSide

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

        // Interchange Alert (Metro multi-leg transfer)
        if (
            transitMode == TransitMode.METRO &&
            nextStop.isInterchange &&
            snapshot.nextStopIndex < stops.lastIndex &&
            snapshot.nextStopIndex !in alertedInterchangeIndices &&
            justBeforeNextStop
        ) {
            alertedInterchangeIndices.add(snapshot.nextStopIndex)
            alertedTwoMinStopIndices.add(snapshot.nextStopIndex)
            val minsLeft = ceil(snapshot.etaToDestSec / 60.0).toInt().coerceAtLeast(1)
            events.add(
                JourneyAlertEvent.InterchangeApproaching(
                    stopIndex = snapshot.nextStopIndex,
                    stationName = nextStop.name,
                    nextLineName = nextStop.lineName.ifBlank { "connecting line" },
                    isWalkTransfer = nextStop.isWalkTransfer,
                    stopsLeftToDestination = snapshot.stopsLeftToDestination,
                    minutesLeftToDest = minsLeft,
                    distanceLeftM = snapshot.distToDestM,
                    doorSide = resolvedDoorSide,
                )
            )
            return events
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
                    doorSide = resolvedDoorSide,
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

        // Rule 4: Approaching an earlier intermediate stop (> 3 stops remain)
        val intermediateApproaching = if (transitMode == TransitMode.METRO) {
            justBeforeNextStop
        } else {
            snapshot.etaToNextStopSec <= TWO_MINUTES_SEC
        }
        if (
            snapshot.stopsLeftToDestination > 3 &&
            intermediateApproaching &&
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
                    doorSide = resolvedDoorSide,
                )
            )
        }

        return events
    }

    companion object {
        private const val TWO_MINUTES_SEC = 120
        private const val PRE_DEST_STOP_ALERT_SEC = 120
        private const val PRE_DEST_STOP_ALERT_DIST_M = 500.0
        private const val METRO_PRE_ALERT_DIST_M = 400.0
    }
}

package com.cityzip.live.notifications

import com.cityzip.live.location.JourneyEstimateSnapshot
import com.cityzip.live.model.JourneyPositionSource
import com.cityzip.live.model.JourneyStopDto
import com.cityzip.live.model.TransitMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JourneyAlertEvaluatorTest {

    private val stops = listOf(
        JourneyStopDto("s0", "Origin", 28.55, 77.20, 1, 0.0),
        JourneyStopDto("s1", "Hauz Khas", 28.56, 77.20, 2, 600.0),
        JourneyStopDto("s2", "Green Park", 28.57, 77.20, 3, 1200.0),
        JourneyStopDto("s3", "INA", 28.58, 77.20, 4, 1800.0),
        JourneyStopDto("s4", "Destination", 28.59, 77.20, 5, 2400.0),
    )

    @Test
    fun emitsIntermediateAndThirdSecondFirstLastStopAlertsWithoutDuplicates() {
        val eval = JourneyAlertEvaluator()

        // 4 stops left, 90s before Hauz Khas -> emits 2-min approaching alert once
        val snapFourLeft = JourneyEstimateSnapshot(
            currentStopIndex = 0,
            nextStopIndex = 1,
            stopsLeftToDestination = 4,
            etaToNextStopSec = 90,
            etaToDestSec = 420,
            distToNextStopM = 350.0,
            distToDestM = 2000.0,
            source = JourneyPositionSource.GPS,
        )
        val firstAlerts = eval.evaluate(snapFourLeft, stops)
        assertEquals(1, firstAlerts.size)
        val approaching = firstAlerts.first() as JourneyAlertEvent.StopApproachingTwoMin
        assertEquals("Origin", approaching.currentStopName)
        assertEquals("Hauz Khas", approaching.nextStopName)
        assertEquals(4, approaching.stopsLeftToDestination)

        // Repeated tick for same stop should not duplicate
        assertTrue(eval.evaluate(snapFourLeft.copy(etaToNextStopSec = 60), stops).isEmpty())

        // 3 stops left (approaching 3rd last stop Green Park) while still far -> waits
        val snapThreeFar = JourneyEstimateSnapshot(
            currentStopIndex = 1,
            nextStopIndex = 2,
            stopsLeftToDestination = 3,
            etaToNextStopSec = 240,
            etaToDestSec = 400,
            distToNextStopM = 950.0,
            distToDestM = 2150.0,
            source = JourneyPositionSource.GPS,
        )
        assertTrue(eval.evaluate(snapThreeFar, stops).isEmpty())

        // Just before 3rd last stop (Green Park) -> emits ThreeStopsBeforeDestination once
        val snapThreeClose = snapThreeFar.copy(
            etaToNextStopSec = 75,
            etaToDestSec = 260,
            distToNextStopM = 380.0,
            distToDestM = 1580.0,
        )
        val threeLeftAlerts = eval.evaluate(snapThreeClose, stops)
        assertEquals(1, threeLeftAlerts.size)
        val threeLeftEvent = threeLeftAlerts.first() as JourneyAlertEvent.ThreeStopsBeforeDestination
        assertEquals("Green Park", threeLeftEvent.thirdLastStopName)
        assertEquals("Destination", threeLeftEvent.destinationName)
        assertTrue(eval.evaluate(snapThreeClose.copy(etaToNextStopSec = 30), stops).isEmpty())

        // Just before 2nd last stop (INA) -> emits TwoStopsBeforeDestination once
        val snapTwoLeft = JourneyEstimateSnapshot(
            currentStopIndex = 2,
            nextStopIndex = 3,
            stopsLeftToDestination = 2,
            etaToNextStopSec = 95,
            etaToDestSec = 210,
            distToNextStopM = 420.0,
            distToDestM = 1020.0,
            source = JourneyPositionSource.GPS,
        )
        val twoLeftAlerts = eval.evaluate(snapTwoLeft, stops)
        assertEquals(1, twoLeftAlerts.size)
        val twoLeftEvent = twoLeftAlerts.first() as JourneyAlertEvent.TwoStopsBeforeDestination
        assertEquals("INA", twoLeftEvent.nextStopName)
        assertEquals("Destination", twoLeftEvent.destinationName)
        assertTrue(eval.evaluate(snapTwoLeft.copy(etaToDestSec = 190), stops).isEmpty())

        // Reaching 2nd last stop (INA) -> 1 stop left to Destination -> emits OneStopBeforeDestination once
        val snapPenultimate = JourneyEstimateSnapshot(
            currentStopIndex = 3,
            nextStopIndex = 4,
            stopsLeftToDestination = 1,
            etaToNextStopSec = 100,
            etaToDestSec = 100,
            distToNextStopM = 550.0,
            distToDestM = 550.0,
            source = JourneyPositionSource.GPS,
        )
        val destAlerts = eval.evaluate(snapPenultimate, stops)
        assertEquals(1, destAlerts.size)
        val destEvent = destAlerts.first() as JourneyAlertEvent.OneStopBeforeDestination
        assertEquals("Destination", destEvent.destinationName)
        assertEquals(550.0, destEvent.distanceLeftM, 0.1)

        // Repeated tick while 1 stop left should not duplicate
        assertTrue(eval.evaluate(snapPenultimate.copy(etaToDestSec = 45), stops).isEmpty())
    }

    @Test
    fun evaluate_emitsCustomStopAlertOnceWhenApproachingSelectedStop() {
        val eval = JourneyAlertEvaluator()
        val snap = JourneyEstimateSnapshot(
            estimatedDistM = 900.0,
            estimatedSpeedMps = 5.0,
            currentStopIndex = 1,
            nextStopIndex = 2,
            stopsLeftToDestination = 3,
            etaToNextStopSec = 60,
            etaToDestSec = 300,
            distToNextStopM = 300.0,
            distToDestM = 1500.0,
            source = JourneyPositionSource.GPS,
        )

        val events = eval.evaluate(snap, stops, customAlertStopIndices = setOf(2))
        assertTrue(events.any { it is JourneyAlertEvent.CustomStopApproaching && it.stopIndex == 2 && it.stopName == "Green Park" })

        val repeatEvents = eval.evaluate(snap.copy(estimatedDistM = 1000.0), stops, customAlertStopIndices = setOf(2))
        assertTrue(repeatEvents.none { it is JourneyAlertEvent.CustomStopApproaching })
    }

    @Test
    fun metroMode_emitsPreArrivalAndInterchangeWithDoorSide() {
        val metroStops = listOf(
            JourneyStopDto("metro:1", "Civil Lines", 28.67, 77.22, 1, 0.0, lineKey = "YELLOW", lineName = "Yellow Line"),
            JourneyStopDto("metro:2", "Kashmere Gate", 28.66, 77.22, 2, 1200.0, lineKey = "RED", lineName = "Red Line", isInterchange = true, doorSide = "RIGHT"),
            JourneyStopDto("metro:3", "Tis Hazari", 28.66, 77.21, 3, 2400.0, lineKey = "RED", lineName = "Red Line", doorSide = "LEFT"),
            JourneyStopDto("metro:4", "Pul Bangash", 28.66, 77.20, 4, 3600.0, lineKey = "RED", lineName = "Red Line"),
            JourneyStopDto("metro:5", "Pratap Nagar", 28.66, 77.19, 5, 4800.0, lineKey = "RED", lineName = "Red Line"),
        )
        val eval = JourneyAlertEvaluator()

        // Far from interchange (> 400m & > 35s) -> no alert yet
        val farSnap = JourneyEstimateSnapshot(
            currentStopIndex = 0,
            nextStopIndex = 1,
            stopsLeftToDestination = 4,
            etaToNextStopSec = 70,
            etaToDestSec = 420,
            distToNextStopM = 850.0,
            distToDestM = 4450.0,
            source = JourneyPositionSource.GPS,
        )
        assertTrue(eval.evaluate(farSnap, metroStops, transitMode = TransitMode.METRO, preArrivalLeadSec = 35).isEmpty())

        // Entering 35s / 400m pre-arrival window for interchange Kashmere Gate -> emits InterchangeApproaching
        val approachInterchange = farSnap.copy(
            etaToNextStopSec = 28,
            distToNextStopM = 320.0,
            activeDoorSide = "RIGHT",
        )
        val interchangeEvents = eval.evaluate(approachInterchange, metroStops, transitMode = TransitMode.METRO, preArrivalLeadSec = 35)
        assertEquals(1, interchangeEvents.size)
        val ic = interchangeEvents.first() as JourneyAlertEvent.InterchangeApproaching
        assertEquals("Kashmere Gate", ic.stationName)
        assertEquals("Red Line", ic.nextLineName)
        assertEquals("RIGHT", ic.doorSide)

        // Repeat tick at same interchange does not duplicate
        assertTrue(eval.evaluate(approachInterchange.copy(etaToNextStopSec = 10), metroStops, transitMode = TransitMode.METRO, preArrivalLeadSec = 35).isEmpty())

        // Approaching next regular station Tis Hazari (via audio) -> emits StopApproachingTwoMin with LEFT door side
        val approachTis = JourneyEstimateSnapshot(
            currentStopIndex = 1,
            nextStopIndex = 2,
            stopsLeftToDestination = 3,
            etaToNextStopSec = 25,
            etaToDestSec = 260,
            distToNextStopM = 280.0,
            distToDestM = 2680.0,
            source = JourneyPositionSource.AUDIO_ANNOUNCEMENT,
            activeDoorSide = "LEFT",
        )
        val tisEvents = eval.evaluate(approachTis, metroStops, transitMode = TransitMode.METRO, preArrivalLeadSec = 35)
        assertEquals(1, tisEvents.size)
        val threeBefore = tisEvents.first() as JourneyAlertEvent.ThreeStopsBeforeDestination
        assertEquals("Tis Hazari", threeBefore.thirdLastStopName)
    }
}

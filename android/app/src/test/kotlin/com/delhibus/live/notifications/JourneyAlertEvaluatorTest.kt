package com.delhibus.live.notifications

import com.delhibus.live.location.JourneyEstimateSnapshot
import com.delhibus.live.model.JourneyPositionSource
import com.delhibus.live.model.JourneyStopDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JourneyAlertEvaluatorTest {

    private val stops = listOf(
        JourneyStopDto("s0", "Origin", 28.56, 77.20, 1, 0.0),
        JourneyStopDto("s1", "Green Park", 28.57, 77.20, 2, 600.0),
        JourneyStopDto("s2", "INA", 28.58, 77.20, 3, 1200.0),
        JourneyStopDto("s3", "Destination", 28.59, 77.20, 4, 1800.0),
    )

    @Test
    fun emitsTwoMinAlertOncePerStopAndFlashingAlertOneStopBeforeDest() {
        val eval = JourneyAlertEvaluator()

        // 90 seconds before Green Park (2+ stops left) -> emits 2-min approaching alert once
        val snap1 = JourneyEstimateSnapshot(
            currentStopIndex = 0,
            nextStopIndex = 1,
            stopsLeftToDestination = 3,
            etaToNextStopSec = 90,
            etaToDestSec = 300,
            distToDestM = 1400.0,
            source = JourneyPositionSource.GPS,
        )
        val firstAlerts = eval.evaluate(snap1, stops)
        assertEquals(1, firstAlerts.size)
        val approaching = firstAlerts.first() as JourneyAlertEvent.StopApproachingTwoMin
        assertEquals("Origin", approaching.currentStopName)
        assertEquals("Green Park", approaching.nextStopName)
        assertEquals(3, approaching.stopsLeftToDestination)

        // Repeated tick for same stop should not duplicate
        assertTrue(eval.evaluate(snap1.copy(etaToNextStopSec = 60), stops).isEmpty())

        // 2 stops left -> emits TwoStopsBeforeDestination once
        val snapTwoLeft = JourneyEstimateSnapshot(
            currentStopIndex = 1,
            nextStopIndex = 2,
            stopsLeftToDestination = 2,
            etaToNextStopSec = 100,
            etaToDestSec = 210,
            distToDestM = 1100.0,
            source = JourneyPositionSource.GPS,
        )
        val twoLeftAlerts = eval.evaluate(snapTwoLeft, stops)
        assertEquals(1, twoLeftAlerts.size)
        val twoLeftEvent = twoLeftAlerts.first() as JourneyAlertEvent.TwoStopsBeforeDestination
        assertEquals("INA", twoLeftEvent.nextStopName)
        assertEquals("Destination", twoLeftEvent.destinationName)
        assertTrue(eval.evaluate(snapTwoLeft.copy(etaToDestSec = 190), stops).isEmpty())

        // Reaching penultimate stop (INA) -> 1 stop left to Destination -> emits flashing alert once
        val snapPenultimate = JourneyEstimateSnapshot(
            currentStopIndex = 2,
            nextStopIndex = 3,
            stopsLeftToDestination = 1,
            etaToNextStopSec = 100,
            etaToDestSec = 100,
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
}

package com.cityzip.live.notifications

import com.cityzip.live.model.ApproachingBusDto
import com.cityzip.live.model.BusDetailsResponse
import com.cityzip.live.model.RouteStopDetailDto
import com.cityzip.live.model.VehicleDetailDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BusArrivalWatchEvaluatorTest {

    private val routeStops = listOf(
        RouteStopDetailDto("s1", "Stop 1", 1, 0.0, state = "passed"),
        RouteStopDetailDto("s2", "Stop 2", 2, 0.6, state = "current", isCurrentStop = true),
        RouteStopDetailDto("s3", "Stop 3 (1 stop earlier)", 3, 1.2, state = "upcoming"),
        RouteStopDetailDto("s4", "My Stop", 4, 1.8, state = "upcoming", isOriginStop = true),
        RouteStopDetailDto("s5", "Destination", 5, 2.5, state = "upcoming", isLastStop = true),
    )

    @Test
    fun triggersWhenBusIsOneStopBeforeOriginStop() {
        val twoStopsAway = BusDetailsResponse(
            routeId = "502DOWN",
            routeNumber = "502",
            stops = routeStops,
            vehicle = VehicleDetailDto(
                vehicleId = "DL51EV1111",
                currentStopName = "Stop 2",
                currentStopSequence = 2,
                distanceToOriginKm = 1.2,
                etaMinutes = 4,
                expectedCurrentStopName = "Stop 2",
                expectedCurrentStopSequence = 2,
                expectedDistanceToOriginKm = 1.1,
                expectedEtaMinutes = 4,
            ),
        )
        val evalTwo = evaluateBusDetailsForAlarm(twoStopsAway, useExpectedLocation = true)
        assertFalse(evalTwo.shouldTrigger)
        assertEquals(2, evalTwo.stopsAway)

        // Expected location reaches Stop 3 (1 stop earlier than My Stop) -> triggers
        val oneStopEarlierExpected = twoStopsAway.copy(
            vehicle = twoStopsAway.vehicle!!.copy(
                expectedCurrentStopName = "Stop 3 (1 stop earlier)",
                expectedCurrentStopSequence = 3,
                expectedDistanceToOriginKm = 0.65,
                expectedEtaMinutes = 3,
            )
        )
        val evalExpected = evaluateBusDetailsForAlarm(oneStopEarlierExpected, useExpectedLocation = true)
        assertTrue(evalExpected.shouldTrigger)
        assertEquals(1, evalExpected.stopsAway)
        assertEquals("Stop 3 (1 stop earlier)", evalExpected.nearStopName)

        // With expected location disabled, still uses raw GPS stop (2 stops away)
        val evalRaw = evaluateBusDetailsForAlarm(oneStopEarlierExpected, useExpectedLocation = false)
        assertFalse(evalRaw.shouldTrigger)
        assertEquals(2, evalRaw.stopsAway)
    }

    @Test
    fun doesNotTriggerAfterBusAlreadyPassedOriginStop() {
        val passed = BusDetailsResponse(
            routeId = "502DOWN",
            routeNumber = "502",
            stops = routeStops,
            vehicle = VehicleDetailDto(
                vehicleId = "DL51EV1111",
                currentStopName = "Destination",
                currentStopSequence = 5,
                distanceToOriginKm = 0.0,
                etaMinutes = 0,
            ),
        )
        val eval = evaluateBusDetailsForAlarm(passed, useExpectedLocation = false)
        assertFalse(eval.shouldTrigger)
    }

    @Test
    fun corridorBusFallbackRespectsExpectedAndThresholds() {
        val farBus = ApproachingBusDto(
            vehicleId = "DL1PC0001",
            routeId = "502DOWN",
            routeNumber = "502",
            distanceKm = 1.5,
            etaMinutes = 5,
            expectedDistanceKm = 0.4,
            expectedEtaMinutes = 2,
            nearStop = "Stop 2",
            expectedNearStop = "Stop 3",
        )
        assertTrue(evaluateCorridorBusForAlarm(farBus, useExpectedLocation = true).shouldTrigger)
        assertFalse(evaluateCorridorBusForAlarm(farBus, useExpectedLocation = false).shouldTrigger)
    }

    @Test
    fun busDetailsAlarm_respectsCustomLeadStops() {
        val threeStopsAway = BusDetailsResponse(
            routeId = "502DOWN",
            routeNumber = "502",
            stops = routeStops,
            vehicle = VehicleDetailDto(
                vehicleId = "DL51EV1111",
                currentStopName = "Stop 1",
                currentStopSequence = 1,
                distanceToOriginKm = 2.0,
                etaMinutes = 8,
            ),
        )
        assertFalse(evaluateBusDetailsForAlarm(threeStopsAway, useExpectedLocation = false, leadStops = 1).shouldTrigger)
        assertFalse(evaluateBusDetailsForAlarm(threeStopsAway, useExpectedLocation = false, leadStops = 2).shouldTrigger)
        assertTrue(evaluateBusDetailsForAlarm(threeStopsAway, useExpectedLocation = false, leadStops = 3).shouldTrigger)
    }
}

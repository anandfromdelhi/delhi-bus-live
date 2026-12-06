package com.delhibus.live.ui.journey

import com.delhibus.live.location.JourneyEstimateSnapshot
import com.delhibus.live.model.JourneyPolylinePointDto
import com.delhibus.live.model.JourneyRouteOptionDto
import com.delhibus.live.model.JourneyStopDto
import org.junit.Assert.assertEquals
import org.junit.Test

class DelhiJourneyMapHelperTest {

    private val sampleRoute = JourneyRouteOptionDto(
        routeId = "502DOWN",
        routeNumber = "502",
        totalDistanceM = 2000.0,
        stops = listOf(
            JourneyStopDto("s1", "AIIMS", 28.567, 77.207, 1, 0.0),
            JourneyStopDto("s2", "INA", 28.575, 77.209, 2, 1000.0),
            JourneyStopDto("s3", "Jor Bagh", 28.585, 77.212, 3, 2000.0),
        ),
        polyline = listOf(
            JourneyPolylinePointDto(28.567, 77.207, 0.0),
            JourneyPolylinePointDto(28.571, 77.208, 500.0),
            JourneyPolylinePointDto(28.575, 77.209, 1000.0),
            JourneyPolylinePointDto(28.580, 77.211, 1500.0),
            JourneyPolylinePointDto(28.585, 77.212, 2000.0),
        ),
    )

    @Test
    fun splitJourneyPolyline_splitsPassedAndRemainingConnectedAtBoundary() {
        val split = splitJourneyPolyline(
            route = sampleRoute,
            estimatedDistM = 1100.0,
            currentStopIndex = 1,
        )

        assertEquals(3, split.passed.size)
        assertEquals(28.575 to 77.209, split.passed.last())
        // Remaining begins with the boundary point from passed for a seamless join
        assertEquals(3, split.remaining.size)
        assertEquals(28.575 to 77.209, split.remaining.first())
        assertEquals(28.585 to 77.212, split.remaining.last())
    }

    @Test
    fun resolveJourneyBusPosition_prefersSnappedAndFallsBackToCurrentStop() {
        val snapped = resolveJourneyBusPosition(
            route = sampleRoute,
            estimate = JourneyEstimateSnapshot(
                currentStopIndex = 1,
                snappedLat = 28.576,
                snappedLon = 77.2095,
            ),
        )
        assertEquals(28.576 to 77.2095, snapped)

        val fallback = resolveJourneyBusPosition(
            route = sampleRoute,
            estimate = JourneyEstimateSnapshot(currentStopIndex = 1),
        )
        assertEquals(28.575 to 77.209, fallback)
    }
}

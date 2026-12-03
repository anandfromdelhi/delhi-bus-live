package com.delhibus.live.location

import com.delhibus.live.model.JourneyPolylinePointDto
import com.delhibus.live.model.JourneyPositionSource
import com.delhibus.live.model.JourneyStopDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JourneyPositionEstimatorTest {

    private fun sampleStops(): List<JourneyStopDto> {
        // ~500m per stop northward along 77.20773
        val stepLat = 500.0 / 111_132.92
        return listOf(
            JourneyStopDto("s0", "AIIMS", 28.5670, 77.20773, 1, 0.0),
            JourneyStopDto("s1", "INA Market", 28.5670 + stepLat, 77.20773, 2, 500.0),
            JourneyStopDto("s2", "Jor Bagh", 28.5670 + 2 * stepLat, 77.20773, 3, 1000.0),
            JourneyStopDto("s3", "Kashmere Gate", 28.5670 + 3 * stepLat, 77.20773, 4, 1500.0),
        )
    }

    private fun samplePolyline(stops: List<JourneyStopDto>): List<JourneyPolylinePointDto> {
        return stops.map { JourneyPolylinePointDto(it.lat, it.lon, it.distanceFromOriginM) }
    }

    @Test
    fun rejectsOutliersAndSmoothlyTracksRoute() {
        val stops = sampleStops()
        val estimator = JourneyPositionEstimator(graceLossTimeoutMs = 20_000L)
        estimator.reset(stops, samplePolyline(stops), nowMs = 1_000L)

        // Initial valid fix near stop 0
        assertTrue(estimator.onGpsSample(stops[0].lat, stops[0].lon, 12f, 6.0f, nowMs = 2_000L))
        // Wild off-route spike (1 km east) is rejected
        assertFalse(estimator.onGpsSample(stops[1].lat, stops[1].lon + 0.015, 15f, 8.0f, nowMs = 4_000L))

        // Valid fix near stop 1 (500m ahead after 50s)
        assertTrue(estimator.onGpsSample(stops[1].lat, stops[1].lon, 10f, 9.0f, nowMs = 52_000L))
        val snap = estimator.tick(nowMs = 52_500L, isSystemLocationEnabled = true)
        assertEquals(JourneyPositionSource.GPS, snap.source)
        assertFalse(snap.isPositionLost)
        assertTrue("Expected smoothed position > 250m, got ${snap.estimatedDistM}", snap.estimatedDistM > 250.0)
    }

    @Test
    fun waitsGracePeriodBeforeReportingGpsLossAndUsesCellFallback() {
        val stops = sampleStops()
        val estimator = JourneyPositionEstimator(graceLossTimeoutMs = 20_000L)
        estimator.reset(stops, samplePolyline(stops), nowMs = 0L)

        // Establish fix at t=1_000
        assertTrue(estimator.onGpsSample(stops[0].lat, stops[0].lon, 12f, 5.0f, nowMs = 1_000L))

        // At t=12_000 (11s without fix), still within 20s grace window -> not lost
        val midSnap = estimator.tick(nowMs = 12_000L, isSystemLocationEnabled = true)
        assertFalse(midSnap.isPositionLost)

        // Cell tower estimate arrives at t=15_000 -> keeps tracking via CELL_TOWER
        estimator.onCellTowerEstimate(cellDistM = 520.0, spreadM = 200.0, nowMs = 15_000L)
        val cellSnap = estimator.tick(nowMs = 16_000L, isSystemLocationEnabled = true)
        assertFalse(cellSnap.isPositionLost)
        assertEquals(JourneyPositionSource.CELL_TOWER, cellSnap.source)

        // At t=40_000 (25s after last fix), finally marks position lost
        val lostSnap = estimator.tick(nowMs = 40_000L, isSystemLocationEnabled = true)
        assertTrue(lostSnap.isPositionLost)
        assertEquals(JourneyPositionSource.UNAVAILABLE, lostSnap.source)
    }
}

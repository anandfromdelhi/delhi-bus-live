package com.cityzip.live.location

import com.cityzip.live.model.JourneyPolylinePointDto
import com.cityzip.live.model.JourneyPositionSource
import com.cityzip.live.model.JourneyStopDto
import com.cityzip.live.model.TransitMode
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

    @Test
    fun gpsOffWaitsForCellTowerFetchAndPromptsOnlyWhenCoverageMissing() {
        val stops = sampleStops()
        val estimator = JourneyPositionEstimator(graceLossTimeoutMs = 20_000L)
        estimator.reset(stops, samplePolyline(stops), nowMs = 0L)

        // While server cell-tower fetch is still running, do not prompt prematurely
        val pendingSnap = estimator.tick(
            nowMs = 2_000L,
            isSystemLocationEnabled = false,
            cellFetchCompleted = false,
            hasRouteCellCoverage = false,
        )
        assertFalse(pendingSnap.isPositionLost)

        // When server cell-tower fetch completes with coverage and returns a match, track via CELL_TOWER without prompt
        estimator.onCellTowerEstimate(cellDistM = 480.0, spreadM = 180.0, nowMs = 3_000L)
        val cellSnap = estimator.tick(
            nowMs = 4_000L,
            isSystemLocationEnabled = false,
            cellFetchCompleted = true,
            hasRouteCellCoverage = true,
        )
        assertFalse(cellSnap.isPositionLost)
        assertEquals(JourneyPositionSource.CELL_TOWER, cellSnap.source)

        // If GPS is off AND route has zero server cell-tower coverage with no fix, prompt right away
        val noCoverageEstimator = JourneyPositionEstimator(graceLossTimeoutMs = 20_000L)
        noCoverageEstimator.reset(stops, samplePolyline(stops), nowMs = 0L)
        val promptSnap = noCoverageEstimator.tick(
            nowMs = 2_000L,
            isSystemLocationEnabled = false,
            cellFetchCompleted = true,
            hasRouteCellCoverage = false,
        )
        assertTrue(promptSnap.isPositionLost)
        assertEquals(JourneyPositionSource.UNAVAILABLE, promptSnap.source)
    }

    @Test
    fun updateRoutePreservingProgressExtendsDestinationWithoutLosingPosition() {
        val stops = sampleStops()
        val estimator = JourneyPositionEstimator(graceLossTimeoutMs = 20_000L)
        estimator.reset(stops, samplePolyline(stops), nowMs = 1_000L)

        // Move to stop 1 (500m)
        assertTrue(estimator.onGpsSample(stops[0].lat, stops[0].lon, 10f, 6.0f, nowMs = 2_000L))
        assertTrue(estimator.onGpsSample(stops[1].lat, stops[1].lon, 10f, 8.0f, nowMs = 52_000L))
        val beforeSnap = estimator.tick(nowMs = 52_500L, isSystemLocationEnabled = true)
        assertTrue(beforeSnap.estimatedDistM > 250.0)

        // Extend route with an extra stop at 2000m
        val stepLat = 500.0 / 111_132.92
        val extendedStops = stops + JourneyStopDto("s4", "ISBT Terminal", 28.5670 + 4 * stepLat, 77.20773, 5, 2000.0)
        estimator.updateRoutePreservingProgress(extendedStops, samplePolyline(extendedStops), nowMs = 53_000L)

        val afterSnap = estimator.tick(nowMs = 53_500L, isSystemLocationEnabled = true)
        assertEquals(JourneyPositionSource.GPS, afterSnap.source)
        assertFalse(afterSnap.isPositionLost)
        assertEquals(2000.0, afterSnap.totalDistM, 0.1)
        assertTrue(afterSnap.estimatedDistM >= beforeSnap.estimatedDistM)
        assertEquals(beforeSnap.stopsLeftToDestination + 1, afterSnap.stopsLeftToDestination)
    }

    @Test
    fun metroTunnelDelayGuardCapsDeadReckoningAndAudioSnapsStation() {
        val stepLat = 1_000.0 / 111_132.92
        val metroStops = listOf(
            JourneyStopDto("metro:8", "Kashmere Gate", 28.6679, 77.2280, 1, 0.0),
            JourneyStopDto("metro:9", "Chandni Chowk", 28.6679 + stepLat, 77.2280, 2, 1_000.0),
            JourneyStopDto("metro:10", "Chawri Bazar", 28.6679 + 2 * stepLat, 77.2280, 3, 2_000.0),
        )
        val estimator = JourneyPositionEstimator(graceLossTimeoutMs = 20_000L)
        estimator.reset(metroStops, samplePolyline(metroStops), nowMs = 0L, transitMode = TransitMode.METRO)

        // Initial GPS lock at origin before entering tunnel
        assertTrue(estimator.onGpsSample(metroStops[0].lat, metroStops[0].lon, 10f, 12.0f, nowMs = 1_000L))

        // Dead reckon inside tunnel for 120s in 4s ticks -> capped below 850m (85% of first 1km span) & delayed
        var snap = estimator.tick(nowMs = 1_000L)
        var t = 5_000L
        while (t <= 121_000L) {
            snap = estimator.tick(nowMs = t, isSystemLocationEnabled = true)
            t += 4_000L
        }
        assertTrue("Dead reckoning should cap before 860m, got ${snap.estimatedDistM}", snap.estimatedDistM <= 860.0)
        assertTrue("Extended tunnel dwell should flag delay", snap.isDelayed)
        assertEquals(0, snap.currentStopIndex)

        // Audio announcement detects "Next station is Chandni Chowk, doors open on the right"
        estimator.onAudioAnnouncementEstimate(
            stopIndex = 1,
            isApproaching = true,
            doorSide = "RIGHT",
            nowMs = 122_000L,
        )
        val audioSnap = estimator.tick(nowMs = 123_000L, isSystemLocationEnabled = true)
        assertEquals(JourneyPositionSource.AUDIO_ANNOUNCEMENT, audioSnap.source)
        assertEquals("RIGHT", audioSnap.activeDoorSide)
        assertFalse(audioSnap.isDelayed)
        assertTrue(audioSnap.estimatedDistM >= 750.0)
    }
}

package com.delhibus.live.ui.corridor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashTimelineTest {

    @Test
    fun splashDuration_isOneSecond() {
        assertEquals(1000, SPLASH_TOTAL_DURATION_MS)
    }

    @Test
    fun splashTimeline_establishingApproachCoverAndBrandingPhasesAreConsistent() {
        val start = computeSplashTimeline(0f)
        val establishEnd = computeSplashTimeline(0.25f)
        val midApproach = computeSplashTimeline(0.50f)
        val approachEnd = computeSplashTimeline(0.70f)
        val fullCover = computeSplashTimeline(0.85f)
        val end = computeSplashTimeline(1.0f)

        // 0.00 - 0.25s: Bus approaches from the right in the distance
        assertTrue(start.busNormX > 0.15f)
        assertTrue(establishEnd.busNormX > 0.10f)
        assertTrue(establishEnd.busScale > start.busScale)
        assertEquals(0f, start.busCoverAlpha, 0.001f)
        assertEquals(0f, start.brandingBgAlpha, 0.001f)

        // 0.25 - 0.70s: Bus accelerates toward center with motion blur and growing scale
        assertTrue(midApproach.motionBlurIntensity > 0.5f)
        assertTrue(midApproach.busNormX < establishEnd.busNormX)
        assertEquals(0f, approachEnd.busNormX, 0.001f)
        assertTrue(approachEnd.busScale > establishEnd.busScale * 5f)

        // 0.70 - 0.85s: Bus completely fills the screen
        assertTrue(fullCover.busScale >= 5.0f)
        assertEquals(1f, fullCover.busCoverAlpha, 0.001f)

        // 0.85 - 1.00s: Clean themed background reveals centered DELHI BUS LIVE
        assertEquals(1f, end.brandingBgAlpha, 0.001f)
        assertEquals(1f, end.brandTextAlpha, 0.001f)
        assertEquals(1f, end.brandTextScale, 0.001f)
        assertEquals(0f, end.motionBlurIntensity, 0.001f)
    }
}

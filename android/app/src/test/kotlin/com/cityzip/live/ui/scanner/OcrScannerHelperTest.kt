package com.cityzip.live.ui.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrScannerHelperTest {

    @Test
    fun `stability tracker requires consensus before locking and tolerates brief blank frames`() {
        val tracker = OcrStabilityTracker(windowSize = 5, lockThreshold = 3, maxEmptyFramesBeforeReset = 4)

        val d1 = tracker.recordFrame(listOf("543A", "12"))
        assertNull(d1.lockedCandidates)
        assertEquals("543A", d1.leadingCandidate)

        // Simulated LED refresh blank frame should not wipe progress
        val dBlank = tracker.recordFrame(emptyList())
        assertNull(dBlank.lockedCandidates)
        assertEquals("543A", dBlank.leadingCandidate)

        val d2 = tracker.recordFrame(listOf("543A"))
        assertNull(d2.lockedCandidates)

        val d3 = tracker.recordFrame(listOf("543A", "764"))
        assertNotNull(d3.lockedCandidates)
        assertEquals("543A", d3.lockedCandidates!!.first())
    }

    @Test
    fun `stability tracker resets after sustained empty frames`() {
        val tracker = OcrStabilityTracker(windowSize = 5, lockThreshold = 3, maxEmptyFramesBeforeReset = 2)
        tracker.recordFrame(listOf("543"))
        tracker.recordFrame(emptyList())
        val afterReset = tracker.recordFrame(emptyList())
        assertNull(afterReset.leadingCandidate)
        assertNull(afterReset.lockedCandidates)
    }

    @Test
    fun `extractOcrCandidates filters noise and ranks bus routes cleanly`() {
        val raw = """
            DELHI TRANSPORT CORP
            10KM TO AIRPORT
            543A
            GL-23
            42
        """.trimIndent()

        val candidates = extractOcrCandidates(
            mode = OcrScanMode.BUS_ROUTE,
            rawText = raw,
            metroStations = emptyList(),
            allowTextFallback = false,
        )

        assertTrue(candidates.contains("GL-23"))
        assertTrue(candidates.contains("543A"))
        assertTrue(candidates.contains("42"))
        assertTrue(candidates.none { it == "10KM" || it == "DELHI TRANSPORT CORP" })
        // Prefixed routes rank first, then 3-digit routes
        assertEquals("GL-23", candidates[0])
        assertEquals("543A", candidates[1])
    }

    @Test
    fun `extractOcrCandidates returns empty for non-route text when fallback disabled`() {
        val candidates = extractOcrCandidates(
            mode = OcrScanMode.BUS_ROUTE,
            rawText = "NEHRU PLACE TERMINAL\nWELCOME TO DELHI",
            metroStations = emptyList(),
            allowTextFallback = false,
        )
        assertTrue(candidates.isEmpty())
    }
}

package com.cityzip.live.audio

import com.cityzip.live.model.JourneyStopDto
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetroAnnouncementMatcherTest {

    private val routeStops = listOf(
        JourneyStopDto("metro:7", "Civil Lines", 28.677, 77.225, 1, 0.0),
        JourneyStopDto("metro:8", "Kashmere Gate", 28.667, 77.228, 2, 1200.0, isInterchange = true),
        JourneyStopDto("metro:50", "Rajiv Chowk", 28.633, 77.219, 3, 4500.0, isInterchange = true),
        JourneyStopDto("metro:59", "Hauz Khas", 28.543, 77.206, 4, 12000.0, isInterchange = true),
    )

    @Test
    fun parsesEnglishNextStationAndLeftDoors() {
        val event = MetroAnnouncementMatcher.parseAnnouncement(
            transcript = "Next station is Rajiv Chowk. Doors will open on the left.",
            stops = routeStops,
            currentStopIndex = 1,
        )
        assertNotNull(event)
        assertEquals("metro:50", event!!.matchedStopId)
        assertEquals("Rajiv Chowk", event.matchedStopName)
        assertTrue(event.isApproaching)
        assertEquals("LEFT", event.doorSide)
        assertFalse(event.isDelayCue)
    }

    @Test
    fun parsesHindiDevanagariStationAndRightDoors() {
        val event = MetroAnnouncementMatcher.parseAnnouncement(
            transcript = "अगला स्टेशन कश्मीरी गेट है, दरवाजे दाईं ओर खुलेंगे",
            stops = routeStops,
            currentStopIndex = 0,
        )
        assertNotNull(event)
        assertEquals("metro:8", event!!.matchedStopId)
        assertTrue(event.isApproaching)
        assertEquals("RIGHT", event.doorSide)
    }

    @Test
    fun parsesArrivalNowInterchangeAndDelayCues() {
        val arrival = MetroAnnouncementMatcher.parseAnnouncement(
            transcript = "This station is Hauz Khas. Change here for Magenta Line.",
            stops = routeStops,
            currentStopIndex = 2,
        )
        assertNotNull(arrival)
        assertEquals("metro:59", arrival!!.matchedStopId)
        assertFalse(arrival.isApproaching)
        assertTrue(arrival.isInterchangeCue)

        val delay = MetroAnnouncementMatcher.parseAnnouncement(
            transcript = "Passengers, train is delayed due to technical snag. Regret the inconvenience.",
            stops = routeStops,
            currentStopIndex = 1,
        )
        assertNotNull(delay)
        assertTrue(delay!!.isDelayCue)
    }

    @Test
    fun ignoresUnrelatedCrowdChatter() {
        val ignored = MetroAnnouncementMatcher.parseAnnouncement(
            transcript = "Hello brother what time will you reach office today",
            stops = routeStops,
            currentStopIndex = 0,
        )
        assertNull(ignored)
    }

    @Test
    fun acousticGateRejectsLowRumbleAndCapturesSpeechBandUtterance() {
        val gate = AcousticAnnouncementGate(sampleRateHz = 16_000)

        // 1. Feed 40 frames (~1.3s) of 180 Hz tunnel rumble -> must not emit
        val rumbleFrame = FloatArray(512) { i -> (0.08 * sin(2.0 * PI * 180.0 * i / 16_000.0)).toFloat() }
        repeat(40) {
            assertNull(gate.processFrame(rumbleFrame))
        }

        // 2. Feed 45 frames (~1.44s) of 1400 Hz PA chime/speech band, followed by 35 quiet frames
        val paFrame = FloatArray(512) { i -> (0.18 * sin(2.0 * PI * 1400.0 * i / 16_000.0)).toFloat() }
        val quietFrame = FloatArray(512) { 0.002f }
        var captured: FloatArray? = null
        repeat(45) {
            val out = gate.processFrame(paFrame)
            if (out != null) captured = out
        }
        repeat(35) {
            val out = gate.processFrame(quietFrame)
            if (out != null) captured = out
        }
        assertNotNull(captured)
        assertTrue(captured!!.size >= 16_000)
    }

    @Test
    fun bpeHotwordEncoderTokenizesStationNamesIntoValidVocabTokens() {
        val sampleVocab = listOf(
            "<blk> 0",
            "<unk> 2",
            "\u2581 20",
            "\u2581THE 4",
            "\u2581NEXT 100",
            "R 30", "A 31", "J 32", "I 33", "V 34",
            "C 35", "H 36", "O 37", "W 38", "K 39",
            "S 40", "T 41", "ION 42",
        )
        val encoder = BpeHotwordEncoder.fromTokensLines(sampleVocab)
        val encoded = encoder.encodePhrases(listOf("Rajiv Chowk", "Next Station"))
        assertEquals(
            "\u2581 R A J I V \u2581 C H O W K\n\u2581NEXT \u2581 S T A T ION",
            encoded,
        )
    }
}

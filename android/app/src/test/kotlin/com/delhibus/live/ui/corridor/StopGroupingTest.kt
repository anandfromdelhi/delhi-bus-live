package com.delhibus.live.ui.corridor

import com.delhibus.live.model.StopDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StopGroupingTest {

    @Test
    fun compassDirection_mapsCardinalAndBearingsWithNorthUp() {
        assertEquals(
            CompassDirection.NORTH,
            StopDto("1", name = "A", lat = 28.6, lon = 77.2, roadDir = "N").compassDirection(),
        )
        assertEquals(
            CompassDirection.EAST,
            StopDto("2", name = "A", lat = 28.6, lon = 77.2, bearingDeg = 114.4).compassDirection(),
        )
        assertEquals(
            CompassDirection.SOUTH,
            StopDto("3", name = "A", lat = 28.6, lon = 77.2, bearingDeg = 193.6).compassDirection(),
        )
        assertEquals(
            CompassDirection.WEST,
            StopDto("4", name = "A", lat = 28.6, lon = 77.2, bearingDeg = 293.6).compassDirection(),
        )
        assertEquals(
            CompassDirection.NORTH,
            StopDto("5", name = "A", lat = 28.6, lon = 77.2, bearingDeg = 353.8).compassDirection(),
        )
        assertNull(StopDto("6", name = "A", lat = 28.6, lon = 77.2).compassDirection())
    }

    @Test
    fun groupOppositeRoadStops_groupsRamaViharAndOrdersDirections() {
        val west = StopDto("7553", name = "Rama Vihar", lat = 28.72858, lon = 77.04592, roadDir = "W", bearingDeg = 293.6)
        val other = StopDto("61", name = "Sukhbeer Nagar", lat = 28.72763, lon = 77.04895, roadDir = "E", bearingDeg = 110.0)
        val east = StopDto("60", name = "Rama Vihar", lat = 28.72880, lon = 77.04560, roadDir = "E", bearingDeg = 114.4)

        val groups = groupOppositeRoadStops(listOf(west, other, east))

        assertEquals(2, groups.size)
        assertEquals(listOf("60", "7553"), groups[0].stops.map { it.stopId })
        assertEquals(listOf("61"), groups[1].stops.map { it.stopId })
    }

    @Test
    fun groupOppositeRoadStops_handlesSwappedSlashAndMinorSpellingVariants() {
        val aiimsA = StopDto("3004", name = "AIIMS / Safdurjung Hospital", lat = 28.56698, lon = 77.20795, roadDir = "S")
        val unrelated = StopDto("2839", name = "AIIMS Ring Road", lat = 28.56919, lon = 77.21269, roadDir = "E")
        val aiimsB = StopDto("2997", name = "Safdurjung Hospital / AIIMS", lat = 28.56725, lon = 77.20773, roadDir = "N")

        val aiimsGroups = groupOppositeRoadStops(listOf(aiimsA, unrelated, aiimsB))
        assertEquals(2, aiimsGroups.size)
        assertEquals(listOf("2997", "3004"), aiimsGroups[0].stops.map { it.stopId })

        val janakA = StopDto(
            "7752",
            name = "Janakpuri East Nangli Jalib / Janakpuri East Metro Station",
            lat = 28.63307,
            lon = 77.08636,
            roadDir = "E",
        )
        val janakB = StopDto(
            "6244",
            name = "Jankpuri East Metro Station / Janakpuri East Nangli Zalib",
            lat = 28.63306,
            lon = 77.08675,
            roadDir = "W",
        )
        val janakGroups = groupOppositeRoadStops(listOf(janakB, janakA))
        assertEquals(1, janakGroups.size)
        assertEquals(listOf("7752", "6244"), janakGroups[0].stops.map { it.stopId })
    }

    @Test
    fun groupOppositeRoadStops_doesNotGroupFarStopsOrDifferentNumbers() {
        val esiRohini = StopDto("443", name = "ESI Hospital", lat = 28.7268, lon = 77.1263, roadDir = "N")
        val esiOkhla = StopDto("2468", name = "ESI Hospital", lat = 28.5143, lon = 77.2813, roadDir = "S")
        val farGroups = groupOppositeRoadStops(listOf(esiRohini, esiOkhla))
        assertEquals(2, farGroups.size)

        assertFalse(areSimilarStopNames("Rohini Sec 7", "Rohini Sec 8"))
        assertTrue(areSimilarStopNames("Rohini Sec 16/17 Xing", "Rohini Sec16 /17 Xing"))
    }

    @Test
    fun formatStopNameTwoLines_splitsMoreThanTwoWords() {
        assertEquals("IIT Gate", formatStopNameTwoLines("IIT Gate"))
        assertEquals("AIIMS", formatStopNameTwoLines("AIIMS"))
        assertEquals("Mothers\nIntl School", formatStopNameTwoLines("Mothers Intl School"))
        val multi = formatStopNameTwoLines("ISBT Kashmere Gate City Bus Terminal")
        assertEquals(2, multi.lines().size)
    }
}

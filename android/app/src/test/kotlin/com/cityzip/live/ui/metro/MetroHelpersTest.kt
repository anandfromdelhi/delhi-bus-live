package com.cityzip.live.ui.metro

import androidx.compose.ui.graphics.Color
import com.cityzip.live.model.MetroJourneyLegDto
import com.cityzip.live.model.MetroJourneyResponse
import com.cityzip.live.model.MetroJourneyRouteOptionDto
import com.cityzip.live.model.MetroJourneyStopDto
import com.cityzip.live.model.MetroLineDto
import com.cityzip.live.model.MetroSchematicResponse
import com.cityzip.live.model.MetroSchematicStationDto
import com.cityzip.live.ui.corridor.buildAlphabeticalSections
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetroHelpersTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parseMetroColor_parsesValidAndFallsBackOnInvalid() {
        assertEquals(Color(0xFFE53935), parseMetroColor("#E53935"))
        assertEquals(Color(0xFF0284C7), parseMetroColor("not-a-color"))
    }

    @Test
    fun schematicResponse_deserializesCorrectly() {
        val raw = """
            {
              "canvas_width": 1000.0,
              "canvas_height": 1000.0,
              "lines": [
                {
                  "chain_id": "Y_HS",
                  "line_key": "YELLOW",
                  "name": "Yellow Line",
                  "color_hex": "#EAB308",
                  "station_ids": ["8", "50"],
                  "points": [[526.7, 271.5], [485.2, 390.5]]
                }
              ],
              "stations": [
                {
                  "stop_id": "50",
                  "name": "Rajiv Chowk",
                  "x": 485.2,
                  "y": 390.5,
                  "lat": 28.6329,
                  "lon": 77.2196,
                  "station_code": "RC",
                  "is_interchange": true,
                  "is_terminal": false,
                  "priority_tier": 1,
                  "label_anchor": 1,
                  "lines": [{"line_key": "BLUE", "name": "Blue Line", "color_hex": "#1E88E5"}]
                }
              ]
            }
        """.trimIndent()
        val parsed = json.decodeFromString<MetroSchematicResponse>(raw)
        assertEquals(1, parsed.lines.size)
        assertEquals(1, parsed.stations.size)
        assertEquals("Rajiv Chowk", parsed.stations[0].name)
        assertTrue(parsed.stations[0].isInterchange)
        assertEquals(1, parsed.stations[0].priorityTier)
    }

    @Test
    fun journeyResponse_deserializesMultipleRouteOptionsAndGates() {
        val raw = """
            {
              "from_station": {
                "stop_id": "8",
                "name": "Kashmere Gate",
                "lat": 28.6679,
                "lon": 77.2280,
                "gates": [{"gate_name": "Gate No. 1", "landmark": "Towards Mori Gate", "lat": 28.6679, "lon": 77.2280}]
              },
              "to_station": {
                "stop_id": "50",
                "name": "Rajiv Chowk",
                "lat": 28.6329,
                "lon": 77.2196,
                "gates": [{"gate_name": "Gate No. 6", "landmark": "Palika Bazar", "lat": 28.6329, "lon": 77.2196}]
              },
              "routes": [
                {
                  "route_id": "fastest",
                  "tag": "Fastest",
                  "total_minutes": 11,
                  "stops_count": 4,
                  "interchanges_count": 0,
                  "distance_km": 4.2,
                  "fare": {
                    "standard_token_inr": 21,
                    "smart_card_inr": 18.9,
                    "sunday_holiday_inr": 11,
                    "breakdown": "DMRC ₹21"
                  },
                  "legs": []
                }
              ]
            }
        """.trimIndent()
        val parsed = json.decodeFromString<MetroJourneyResponse>(raw)
        assertEquals("Kashmere Gate", parsed.fromStation.name)
        assertEquals("Palika Bazar", parsed.toStation.gates[0].landmark)
        assertEquals(21.0, parsed.routes[0].fare.standardTokenInr, 0.01)
    }

    @Test
    fun metroRouteToJourneyRouteOption_flattensMultiLegWithPrefixedIdsAndInterpolatesSchematic() {
        val route = MetroJourneyRouteOptionDto(
            routeId = "fastest",
            tag = "Fastest",
            totalMinutes = 12,
            stopsCount = 2,
            interchangesCount = 1,
            legs = listOf(
                MetroJourneyLegDto(
                    kind = "METRO",
                    lineKey = "YELLOW",
                    lineName = "Yellow Line",
                    colorHex = "#EAB308",
                    directionHeadsign = "Towards Gurugram",
                    stops = listOf(
                        MetroJourneyStopDto("8", "Kashmere Gate", 28.6679, 77.2280, x = 500.0, y = 200.0),
                        MetroJourneyStopDto("50", "Rajiv Chowk", 28.6329, 77.2196, x = 500.0, y = 400.0, isInterchange = true, doorSide = "RIGHT"),
                    ),
                ),
                MetroJourneyLegDto(
                    kind = "METRO",
                    lineKey = "BLUE",
                    lineName = "Blue Line",
                    colorHex = "#1E88E5",
                    directionHeadsign = "Towards Dwarka",
                    stops = listOf(
                        MetroJourneyStopDto("50", "Rajiv Chowk", 28.6329, 77.2196, x = 500.0, y = 400.0, isInterchange = true),
                        MetroJourneyStopDto("51", "RK Ashram", 28.6332, 77.2085, x = 420.0, y = 400.0),
                    ),
                ),
            ),
        )
        val unified = metroRouteToJourneyRouteOption(route)
        assertEquals(3, unified.stops.size)
        assertEquals("metro:8", unified.stops[0].stopId)
        assertEquals("metro:50", unified.stops[1].stopId)
        assertEquals("metro:51", unified.stops[2].stopId)
        assertTrue(unified.stops[1].isInterchange)
        assertEquals("BLUE", unified.stops[1].lineKey)
        assertEquals("RIGHT", unified.stops[1].doorSide)
        assertTrue(unified.totalDistanceM > 3_000.0)

        val midDist = unified.stops[1].distanceFromOriginM * 0.5
        val pos = interpolateMetroSchematicPosition(unified.stops, midDist, currentStopIndex = 0)
        assertTrue(pos != null)
        assertEquals(500f, pos!!.first, 1.0f)
        assertEquals(300f, pos.second, 5.0f)
    }

    @Test
    fun metroRouteToJourneyRouteOption_doesNotMarkPassThroughInterchangeStationAsTransfer() {
        val route = MetroJourneyRouteOptionDto(
            routeId = "direct",
            tag = "Fastest",
            totalMinutes = 10,
            stopsCount = 3,
            interchangesCount = 0,
            legs = listOf(
                MetroJourneyLegDto(
                    kind = "METRO",
                    lineKey = "YELLOW",
                    lineName = "Yellow Line",
                    colorHex = "#EAB308",
                    directionHeadsign = "Towards Gurugram",
                    stops = listOf(
                        MetroJourneyStopDto("8", "Kashmere Gate", 28.6679, 77.2280, x = 500.0, y = 200.0, isInterchange = true),
                        MetroJourneyStopDto("50", "Rajiv Chowk", 28.6329, 77.2196, x = 500.0, y = 400.0, isInterchange = true),
                        MetroJourneyStopDto("52", "Patel Chowk", 28.6229, 77.2138, x = 500.0, y = 450.0, isInterchange = false),
                    ),
                ),
            ),
        )
        val unified = metroRouteToJourneyRouteOption(route)
        assertEquals(3, unified.stops.size)
        assertFalse(unified.stops[0].isInterchange)
        assertFalse(unified.stops[1].isInterchange)
        assertFalse(unified.stops[2].isInterchange)
    }

    @Test
    fun buildAlphabeticalSections_groupsAndSortsAzWithHashBucketLast() {
        val stations = listOf("Rajiv Chowk", "AIIMS", "Azadpur", "123 Gate", "badarpur")
        val sections = buildAlphabeticalSections(stations) { it }
        assertEquals(listOf("A", "B", "R", "#"), sections.map { it.letter })
        assertEquals(listOf("AIIMS", "Azadpur"), sections[0].items)
        assertEquals(listOf("badarpur"), sections[1].items)
        assertEquals(listOf("Rajiv Chowk"), sections[2].items)
        assertEquals(listOf("123 Gate"), sections[3].items)
    }
}

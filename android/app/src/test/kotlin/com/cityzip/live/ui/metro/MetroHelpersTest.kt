package com.cityzip.live.ui.metro

import androidx.compose.ui.graphics.Color
import com.cityzip.live.model.MetroJourneyResponse
import com.cityzip.live.model.MetroLineDto
import com.cityzip.live.model.MetroSchematicResponse
import com.cityzip.live.model.MetroSchematicStationDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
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
}

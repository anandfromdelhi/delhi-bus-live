package com.cityzip.live.ui.journey

import com.cityzip.live.model.StopEndContextResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EndScreenHelpersTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun stopEndContextResponse_deserializesBusDestinationExtras() {
        val raw = """
            {
              "stop_id": "2997",
              "name": "Kashmere Gate ISBT",
              "lat": 28.6675,
              "lon": 77.2282,
              "nearby_areas": ["Mori Gate", "Civil Lines"],
              "nearby_bus_stops": ["ISBT Gate 1", "St. Stephen's Hospital"],
              "nearby_metro": [
                {
                  "stop_id": "8",
                  "name": "Kashmere Gate",
                  "lat": 28.6679,
                  "lon": 77.2280,
                  "distance_m": 110.0,
                  "lines": []
                }
              ],
              "nearby_feeders": [
                {
                  "route_id": "f1",
                  "mode": "e-Rickshaw",
                  "nearest_stop_name": "Gate 5",
                  "distance_m": 95.0,
                  "headway_minutes": 4
                }
              ]
            }
        """.trimIndent()
        val parsed = json.decodeFromString<StopEndContextResponse>(raw)
        assertEquals("2997", parsed.stopId)
        assertEquals(listOf("Mori Gate", "Civil Lines"), parsed.nearbyAreas)
        assertEquals("Kashmere Gate", parsed.nearbyMetro[0].name)
        assertEquals("e-Rickshaw", parsed.nearbyFeeders[0].mode)
    }

    @Test
    fun rideHailingPackages_matchExpectedPlayStoreIds() {
        assertEquals("com.rapido.passenger", RideHailingProvider.RAPIDO.packageName)
        assertEquals("com.ubercab", RideHailingProvider.UBER.packageName)
        assertEquals("com.olacabs.customer", RideHailingProvider.OLA.packageName)
        assertTrue(RideHailingProvider.UBER.playStoreUrl.contains("com.ubercab"))
    }
}

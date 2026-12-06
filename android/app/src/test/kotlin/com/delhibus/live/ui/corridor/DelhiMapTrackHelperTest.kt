package com.delhibus.live.ui.corridor

import com.delhibus.live.model.ApproachingBusDto
import com.delhibus.live.model.CorridorStopDto
import com.delhibus.live.model.CorridorsResponse
import com.delhibus.live.model.RoadCorridorDto
import com.delhibus.live.model.StopDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DelhiMapTrackHelperTest {

    private val origin = StopDto("2997", name = "AIIMS", lat = 28.56725, lon = 77.20773)

    @Test
    fun resolveBusMapCoordinates_respectsExpectedFlagAndFiltersZeroOrNull() {
        val bus = ApproachingBusDto(
            vehicleId = "V1",
            routeId = "502DOWN",
            routeNumber = "502",
            distanceKm = 1.2,
            etaMinutes = 4,
            lat = 28.55,
            lon = 77.20,
            expectedLat = 28.56,
            expectedLon = 77.21,
        )
        assertEquals(28.56 to 77.21, resolveBusMapCoordinates(bus, useExpectedLocation = true))
        assertEquals(28.55 to 77.20, resolveBusMapCoordinates(bus, useExpectedLocation = false))

        val zeroBus = bus.copy(lat = 0.0, lon = 0.0, expectedLat = null, expectedLon = null)
        assertNull(resolveBusMapCoordinates(zeroBus, useExpectedLocation = true))
    }

    @Test
    fun collectMapBusMarkers_deduplicatesAndOffsetsOverlappingBuses() {
        val bus1 = ApproachingBusDto(
            vehicleId = "V1",
            routeId = "502DOWN",
            routeNumber = "502",
            busType = "blue_electric",
            distanceKm = 0.8,
            etaMinutes = 3,
            lat = 28.555,
            lon = 77.205,
        )
        val bus2SameSpot = ApproachingBusDto(
            vehicleId = "V2",
            routeId = "605DOWN",
            routeNumber = "605",
            busType = "green_dtc",
            distanceKm = 0.8,
            etaMinutes = 3,
            lat = 28.555,
            lon = 77.205,
        )
        val noCoordBus = ApproachingBusDto(
            vehicleId = "V3",
            routeId = "429DOWN",
            routeNumber = "429",
            distanceKm = 1.5,
            etaMinutes = 6,
        )
        val resp = CorridorsResponse(
            origin = origin,
            corridors = listOf(
                RoadCorridorDto("r0", "via Green Park", approachingBuses = listOf(bus1, bus2SameSpot)),
                RoadCorridorDto("r1", "via IIT", approachingBuses = listOf(bus1, noCoordBus)),
            ),
        )

        val markers = collectMapBusMarkers(
            corridors = resp,
            useExpectedLocation = false,
            watchedVehicleId = "V1",
        )

        assertEquals(2, markers.size)
        assertEquals("V1", markers[0].bus.vehicleId)
        assertEquals("V2", markers[1].bus.vehicleId)
        // Second bus at identical coordinates gets offset slightly so pills don't hide each other
        assertNotEquals(markers[0].lat, markers[1].lat)
    }

    @Test
    fun buildCorridorMapPolylines_ordersFurthestToOrigin() {
        val resp = CorridorsResponse(
            origin = origin,
            corridors = listOf(
                RoadCorridorDto(
                    corridorId = "r0",
                    roadLabel = "via Green Park → Yusuf Sarai",
                    corridorStops = listOf(
                        CorridorStopDto("s2", "Yusuf Sarai", 0.65, lat = 28.562, lon = 77.207),
                        CorridorStopDto("s1", "Green Park", 1.35, lat = 28.558, lon = 77.206),
                    ),
                )
            ),
        )

        val lines = buildCorridorMapPolylines(resp)
        assertEquals(1, lines.size)
        assertEquals(3, lines[0].size)
        assertEquals(28.558 to 77.206, lines[0][0])
        assertEquals(28.562 to 77.207, lines[0][1])
        assertEquals(origin.lat to origin.lon, lines[0][2])
    }
}

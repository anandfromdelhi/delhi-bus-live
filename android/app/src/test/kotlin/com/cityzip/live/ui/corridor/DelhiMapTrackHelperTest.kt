package com.cityzip.live.ui.corridor

import com.cityzip.live.model.ApproachingBusDto
import com.cityzip.live.model.CorridorStopDto
import com.cityzip.live.model.CorridorsResponse
import com.cityzip.live.model.RoadCorridorDto
import com.cityzip.live.model.RouteActiveVehicleDto
import com.cityzip.live.model.StopDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun buildCorridorMapPolylines_prefersPerBranchCorridorPolylinesOverMergedStops() {
        val branchA = listOf(listOf(28.5955, 77.3349), listOf(28.6173, 77.3219), listOf(28.6471, 77.3176))
        val branchB = listOf(listOf(28.6144, 77.2909), listOf(28.6153, 77.3218), listOf(28.6471, 77.3176))
        val resp = CorridorsResponse(
            origin = origin,
            corridors = listOf(
                RoadCorridorDto(
                    corridorId = "road_0",
                    roadLabel = "via Noida & Mayur Vihar",
                    corridorStops = listOf(
                        CorridorStopDto("s1", "Noida Sec 12", 6.8, lat = 28.5945, lon = 77.3336),
                        CorridorStopDto("s2", "Mayur Vihar", 6.5, lat = 28.6133, lon = 77.2956),
                    ),
                    corridorPolylines = listOf(branchA, branchB),
                )
            ),
        )

        val lines = buildCorridorMapPolylines(resp)
        assertEquals(2, lines.size)
        assertEquals(listOf(28.5955 to 77.3349, 28.6173 to 77.3219, 28.6471 to 77.3176), lines[0])
        assertEquals(listOf(28.6144 to 77.2909, 28.6153 to 77.3218, 28.6471 to 77.3176), lines[1])
    }

    @Test
    fun delhiNcrBounds_coversNcrCitiesAndExcludesOutsideStates() {
        // Core NCR hubs: Delhi (CP), Gurgaon, Noida, Ghaziabad, Faridabad, Greater Noida, Bahadurgarh
        assertTrue(isInsideDelhiNcr(28.6315, 77.2167)) // Connaught Place, Delhi
        assertTrue(isInsideDelhiNcr(28.4595, 77.0266)) // Gurugram
        assertTrue(isInsideDelhiNcr(28.5355, 77.3910)) // Noida
        assertTrue(isInsideDelhiNcr(28.6692, 77.4538)) // Ghaziabad
        assertTrue(isInsideDelhiNcr(28.4089, 77.3178)) // Faridabad
        assertTrue(isInsideDelhiNcr(28.4744, 77.5040)) // Greater Noida
        assertTrue(isInsideDelhiNcr(28.6924, 76.9200)) // Bahadurgarh

        // Other cities/states outside NCR
        assertFalse(isInsideDelhiNcr(26.9124, 75.7873)) // Jaipur
        assertFalse(isInsideDelhiNcr(27.1767, 78.0081)) // Agra
        assertFalse(isInsideDelhiNcr(30.7333, 76.7794)) // Chandigarh
        assertFalse(isInsideDelhiNcr(29.6909, 76.9879)) // Karnal
    }

    @Test
    fun clampToDelhiNcr_preservesInsidePointsAndClampsOutliers() {
        assertEquals(28.56725 to 77.20773, clampToDelhiNcr(28.56725, 77.20773))
        assertEquals(
            DELHI_NCR_LAT_NORTH to DELHI_NCR_LON_WEST,
            clampToDelhiNcr(30.7333, 76.50),
        )
        assertEquals(
            DELHI_NCR_LAT_SOUTH to DELHI_NCR_LON_EAST,
            clampToDelhiNcr(26.9124, 78.50),
        )
    }

    @Test
    fun buildCorridorMapPolylines_omitsMultiRouteFallbackAndSplitsLargeJumps() {
        val respMultiRouteNoShape = CorridorsResponse(
            origin = origin,
            corridors = listOf(
                RoadCorridorDto(
                    corridorId = "r_multi",
                    roadLabel = "via Mundka & Kanjhawala",
                    routeIds = listOf("R1", "R2"),
                    corridorStops = listOf(
                        CorridorStopDto("s1", "Jonti", 7.0, lat = 28.765, lon = 77.015),
                        CorridorStopDto("s2", "Mundka", 6.8, lat = 28.682, lon = 77.024),
                    ),
                )
            ),
        )
        assertTrue(buildCorridorMapPolylines(respMultiRouteNoShape).isEmpty())

        val segments = splitPolylineOnJumps(
            listOf(
                28.730 to 77.010,
                28.731 to 77.014,
                28.682 to 77.024, // > 5 km jump
                28.684 to 77.028,
            )
        )
        assertEquals(2, segments.size)
        assertEquals(listOf(28.730 to 77.010, 28.731 to 77.014), segments[0])
        assertEquals(listOf(28.682 to 77.024, 28.684 to 77.028), segments[1])
    }

    @Test
    fun collectRouteMapBusMarkers_filtersZeroCoordsDeduplicatesAndOffsetsOverlaps() {
        val v1 = RouteActiveVehicleDto(vehicleId = "DL51EV3158", lat = 28.567, lon = 77.207)
        val v2Overlap = RouteActiveVehicleDto(vehicleId = "DL51EV2044", lat = 28.567, lon = 77.207)
        val v3Zero = RouteActiveVehicleDto(vehicleId = "DL1PD0000", lat = 0.0, lon = 0.0)

        val markers = collectRouteMapBusMarkers(
            routeNumber = "502",
            activeVehicles = listOf(v1, v1, v2Overlap, v3Zero),
            selectedVehicleId = "DL51EV2044",
        )

        assertEquals(2, markers.size)
        assertEquals("502 • 3158", markers[0].label)
        assertEquals("502 • 2044", markers[1].label)
        assertTrue(markers[1].iconId.endsWith("_s"))
        assertNotEquals(markers[0].lat, markers[1].lat)
    }

    @Test
    fun buildRouteMapPolylineSegments_filtersInvalidAndSplitsJumps() {
        val poly = listOf(
            listOf(0.0, 0.0),
            listOf(28.56, 77.20),
            listOf(28.57, 77.21),
            listOf(28.72, 77.10), // > 5km jump
            listOf(28.73, 77.11),
        )

        val segments = buildRouteMapPolylineSegments(poly)
        assertEquals(2, segments.size)
        assertEquals(listOf(28.56 to 77.20, 28.57 to 77.21), segments[0])
        assertEquals(listOf(28.72 to 77.10, 28.73 to 77.11), segments[1])
    }
}

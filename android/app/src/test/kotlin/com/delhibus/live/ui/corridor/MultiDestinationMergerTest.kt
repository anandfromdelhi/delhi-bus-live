package com.delhibus.live.ui.corridor

import com.delhibus.live.model.ApproachingBusDto
import com.delhibus.live.model.CorridorStopDto
import com.delhibus.live.model.CorridorsResponse
import com.delhibus.live.model.DestinationInput
import com.delhibus.live.model.RoadCorridorDto
import com.delhibus.live.model.StopDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiDestinationMergerTest {

    private val origin = StopDto("2997", name = "AIIMS", lat = 28.567, lon = 77.207)

    private fun bus(
        vid: String,
        routeId: String,
        routeNum: String,
        distKm: Double,
        etaMin: Int,
        destName: String,
    ) = ApproachingBusDto(
        vehicleId = vid,
        routeId = routeId,
        routeNumber = routeNum,
        destinationStopName = destName,
        distanceKm = distKm,
        etaMinutes = etaMin,
    )

    @Test
    fun mergeCorridorResponses_singleDestination_preservesCorridorsAndMapsRoutes() {
        val target = DestinationInput(query = "Kashmere Gate")
        val resp = CorridorsResponse(
            origin = origin,
            destinationQuery = "Kashmere Gate",
            corridors = listOf(
                RoadCorridorDto(
                    corridorId = "road_0",
                    roadLabel = "via Green Park → Yusuf Sarai",
                    routeNumbers = listOf("502"),
                    routeIds = listOf("502DOWN"),
                    soonestEtaMin = 3,
                    approachingBuses = listOf(bus("V1", "502DOWN", "502", 0.8, 3, "Kashmere Gate")),
                )
            ),
        )

        val merged = mergeCorridorResponses(listOf(target to resp), maxKm = 7f)

        assertEquals(1, merged.response.corridors.size)
        assertEquals(listOf("Kashmere Gate"), merged.corridorDestinations["road_0"])
        assertEquals(listOf(target), merged.routeIdToDestinations["502DOWN"])
    }

    @Test
    fun mergeCorridorResponses_multipleDestinations_mergesSharedRoadAndDeduplicatesBuses() {
        val destA = DestinationInput(query = "Nehru Place")
        val destB = DestinationInput(query = "Kalkaji")

        val sharedStop = CorridorStopDto("s1", "Yusuf Sarai", 0.7)
        val respA = CorridorsResponse(
            origin = origin,
            destinationQuery = "Nehru Place",
            corridors = listOf(
                RoadCorridorDto(
                    corridorId = "road_0_502",
                    roadLabel = "via Hauz Khas → Yusuf Sarai",
                    routeNumbers = listOf("502"),
                    routeIds = listOf("502DOWN"),
                    soonestEtaMin = 4,
                    corridorStops = listOf(sharedStop),
                    approachingBuses = listOf(bus("V1", "502DOWN", "502", 1.1, 4, "Nehru Place")),
                )
            ),
        )
        val respB = CorridorsResponse(
            origin = origin,
            destinationQuery = "Kalkaji",
            corridors = listOf(
                RoadCorridorDto(
                    corridorId = "road_0_429",
                    roadLabel = "via Hauz Khas → Yusuf Sarai",
                    routeNumbers = listOf("502", "429"),
                    routeIds = listOf("502DOWN", "429DOWN"),
                    soonestEtaMin = 2,
                    corridorStops = listOf(sharedStop),
                    approachingBuses = listOf(
                        bus("V1", "502DOWN", "502", 1.1, 4, "Nehru Place"),
                        bus("V2", "429DOWN", "429", 0.5, 2, "Kalkaji"),
                    ),
                ),
                RoadCorridorDto(
                    corridorId = "road_1_511",
                    roadLabel = "via Moolchand → Andrews Ganj",
                    routeNumbers = listOf("511"),
                    routeIds = listOf("511DOWN"),
                    soonestEtaMin = 6,
                    approachingBuses = listOf(bus("V3", "511DOWN", "511", 1.8, 6, "Kalkaji")),
                ),
            ),
        )

        val merged = mergeCorridorResponses(listOf(destA to respA, destB to respB), maxKm = 7f)

        assertEquals("Nehru Place, Kalkaji", merged.response.destinationQuery)
        assertEquals(2, merged.response.corridors.size)

        val firstRoad = merged.response.corridors[0]
        assertEquals(2, firstRoad.soonestEtaMin)
        assertEquals(listOf("502", "429"), firstRoad.routeNumbers)
        assertEquals(listOf("V1", "V2"), firstRoad.approachingBuses.map { it.vehicleId })
        assertEquals(
            listOf("Nehru Place", "Kalkaji"),
            merged.corridorDestinations[firstRoad.corridorId],
        )

        val secondRoad = merged.response.corridors[1]
        assertEquals(listOf("Kalkaji"), merged.corridorDestinations[secondRoad.corridorId])
        assertTrue(merged.routeIdToDestinations["429DOWN"]?.any { it.query == "Kalkaji" } == true)
    }
}

package com.cityzip.live.ui.corridor

import com.cityzip.live.model.NearbyBusDto
import org.junit.Assert.assertEquals
import org.junit.Test

class NearbyBusesMapHelperTest {

    private fun bus(id: String, lat: Double, lon: Double) = NearbyBusDto(
        vehicleId = id,
        routeId = "R1",
        routeNumber = "502",
        lat = lat,
        lon = lon,
    )

    @Test
    fun filterNearbyBusesInLatLonBox_removesOutOfFrameBuses() {
        val buses = listOf(
            bus("IN_1", lat = 28.630, lon = 77.220),
            bus("IN_EDGE", lat = 28.600, lon = 77.200),
            bus("OUT_NORTH", lat = 28.670, lon = 77.220),
            bus("OUT_WEST", lat = 28.630, lon = 77.180),
        )

        val visible = filterNearbyBusesInLatLonBox(
            buses = buses,
            southLat = 28.600,
            northLat = 28.660,
            westLon = 77.200,
            eastLon = 77.250,
        )

        assertEquals(listOf("IN_1", "IN_EDGE"), visible.map { it.vehicleId })
    }

    @Test
    fun pruneNearbyBusesOutsideRadius_keepsOnlyBusesWithinNewCenterRadius() {
        val cpLat = 28.6329
        val cpLon = 77.2196
        val dwarkaLat = 28.5921
        val dwarkaLon = 77.0460

        val buses = listOf(
            bus("AT_CP", lat = cpLat, lon = cpLon),
            bus("NEAR_DWARKA", lat = 28.5950, lon = 77.0500),
            bus("AT_DWARKA", lat = dwarkaLat, lon = dwarkaLon),
        )

        val pruned = pruneNearbyBusesOutsideRadius(
            buses = buses,
            centerLat = dwarkaLat,
            centerLon = dwarkaLon,
            radiusM = 5000,
        )

        assertEquals(listOf("NEAR_DWARKA", "AT_DWARKA"), pruned.map { it.vehicleId })
    }
}

package com.delhibus.live.location

import com.delhibus.live.model.JourneyStopDto
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CellTowerStoreTest {

    @Test
    fun aggregatesInPlaceAndRespectsMaxTowersAndTtl() {
        val tempDir = createTempDirectory("cell_store_test").toFile()
        try {
            val file = File(tempDir, "cell_tower_store.json")
            val store = CellTowerStore(
                storageFile = file,
                maxTowers = 3,
                ttlMs = 10_000L,
            )
            val now = 100_000L

            // Repeated observations of the same cell update in place (1 record total)
            store.recordObservation(
                lat = 28.567,
                lon = 77.207,
                nearbyStopIds = listOf("s1"),
                observedCells = listOf(ObservedCell("LTE:404-11-10-100", -75, true)),
                nowMs = now,
                force = true,
            )
            store.recordObservation(
                lat = 28.568,
                lon = 77.207,
                nearbyStopIds = listOf("s2"),
                observedCells = listOf(ObservedCell("LTE:404-11-10-100", -72, true)),
                nowMs = now + 2_000L,
                force = true,
            )
            assertEquals(1, store.stats().towerCount)

            // Adding 3 more distinct towers triggers eviction to cap (maxTowers = 3)
            store.recordObservation(28.570, 77.207, listOf("s3"), listOf(ObservedCell("LTE:404-11-10-200", -80, true)), nowMs = now + 3_000L, force = true)
            store.recordObservation(28.572, 77.207, listOf("s4"), listOf(ObservedCell("LTE:404-11-10-300", -82, true)), nowMs = now + 4_000L, force = true)
            store.recordObservation(28.574, 77.207, listOf("s5"), listOf(ObservedCell("LTE:404-11-10-400", -85, true)), nowMs = now + 5_000L, force = true)

            assertEquals(3, store.stats().towerCount)
            store.flushIfDirty(now + 5_000L)
            assertTrue(file.exists())

            // Reload after TTL expires for older entries
            val reloaded = CellTowerStore(storageFile = file, maxTowers = 3, ttlMs = 10_000L)
            reloaded.load(nowMs = now + 13_500L) // cutoff = 3_500 -> only entries >= 3_500 remain (300 & 400)
            assertTrue(reloaded.stats().towerCount <= 2)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun estimatesPositionFromTaggedStopAnchors() {
        val tempDir = createTempDirectory("cell_match_test").toFile()
        try {
            val store = CellTowerStore(File(tempDir, "store.json"))
            val stops = listOf(
                JourneyStopDto("s0", "Start", 28.560, 77.200, 1, 0.0),
                JourneyStopDto("s1", "Mid", 28.565, 77.200, 2, 550.0),
                JourneyStopDto("s2", "End", 28.570, 77.200, 3, 1100.0),
            )
            store.recordObservation(
                lat = 28.565,
                lon = 77.200,
                nearbyStopIds = listOf("s1"),
                observedCells = listOf(ObservedCell("LTE:404-11-10-999", -70, true)),
                nowMs = 10_000L,
                force = true,
            )

            val match = store.estimateRoutePosition(
                observedCells = listOf(ObservedCell("LTE:404-11-10-999", -74, true)),
                routeStops = stops,
                currentDistHintM = 400.0,
            )
            assertNotNull(match)
            assertEquals(550.0, match!!.estimatedDistM, 5.0)
            assertEquals(1, match.matchedTowerCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun tracksPendingUploadSeparatelyFromDownloadedRecords() {
        val tempDir = createTempDirectory("cell_sync_test").toFile()
        try {
            val store = CellTowerStore(File(tempDir, "store.json"))
            // Local GPS observation is marked pendingUpload = true
            store.recordObservation(
                lat = 28.565,
                lon = 77.200,
                nearbyStopIds = listOf("s1"),
                observedCells = listOf(ObservedCell("LTE:404-11-10-111", -70, true)),
                nowMs = 10_000L,
                force = true,
            )
            // Downloaded crowdsourced tower stays pendingUpload = false
            val merged = store.mergeDownloadedRecords(
                listOf(
                    CellTowerRecord(
                        key = "LTE:404-11-10-222",
                        meanLat = 28.570,
                        meanLon = 77.200,
                        spreadRadiusM = 200.0,
                        sampleCount = 4,
                        lastSeenMs = 9_000L,
                        stopIds = listOf("s2"),
                    )
                ),
                nowMs = 11_000L,
            )
            assertEquals(1, merged)

            val pending = store.recordsPendingUpload()
            assertEquals(1, pending.size)
            assertEquals("LTE:404-11-10-111", pending.first().key)

            store.markUploaded(listOf("LTE:404-11-10-111"))
            assertEquals(0, store.recordsPendingUpload().size)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

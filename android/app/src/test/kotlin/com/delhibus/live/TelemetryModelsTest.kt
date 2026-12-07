package com.delhibus.live.telemetry

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryModelsTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun batchSerializationUsesExpectedSnakeCaseKeys() {
        val req = TelemetryBatchRequest(
            profile = TelemetryInstallProfileDto(
                installId = "inst-abc12345",
                appVersion = "1.1",
                versionCode = 2,
                osSdk = 34,
                osRelease = "14",
                deviceManufacturer = "Samsung",
                deviceModel = "SM-A546E",
                appLanguage = "HINDI",
                themeMode = "DARK",
                viewMode = "MAP",
            ),
            events = listOf(
                TelemetryEventDto(
                    clientTsMs = 1796600000000L,
                    sessionId = "sess1",
                    eventName = "corridor_search",
                    appLanguage = "HINDI",
                    properties = mapOf("dest_name" to "Kashmere Gate"),
                )
            ),
            crashes = listOf(
                TelemetryCrashDto(
                    clientTsMs = 1796600001000L,
                    appVersion = "1.1",
                    versionCode = 2,
                    osSdk = 34,
                    osRelease = "14",
                    deviceModel = "Samsung SM-A546E",
                    appLanguage = "HINDI",
                    screen = "JOURNEY_TRACK",
                    isFatal = false,
                    errorType = "ApiTimeout",
                    errorMessage = "GET /api/corridors timed out",
                    stackTrace = "at Foo.bar(Foo.kt:1)",
                    breadcrumbs = listOf("app_open", "corridor_search"),
                    context = mapOf("path" to "/api/corridors"),
                )
            ),
        )

        val encoded = json.encodeToString(req)
        assertTrue(encoded.contains("\"install_id\":\"inst-abc12345\""))
        assertTrue(encoded.contains("\"event_name\":\"corridor_search\""))
        assertTrue(encoded.contains("\"is_fatal\":false"))

        val decoded = json.decodeFromString<TelemetryBatchResponse>(
            """{"accepted_events":1,"accepted_crashes":1,"backend":"postgres"}"""
        )
        assertEquals(1, decoded.acceptedEvents)
        assertEquals(1, decoded.acceptedCrashes)
        assertEquals("postgres", decoded.backend)
    }
}

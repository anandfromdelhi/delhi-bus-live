package com.cityzip.live.feed

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AppFeedModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `decodes app feed response and resolves media urls`() {
        val raw = """
            {
              "generated_at_ms": 1700000000000,
              "min_supported_version_code": 4,
              "advertise_text": "email us at mahalaxmiagencydelhi@gmail.com for quotes",
              "server_url": "https://new-api.example.com",
              "announcements": [
                {
                  "id": "ann_1",
                  "title": "Service Update",
                  "message": "Check metro timing",
                  "severity": "warning",
                  "action_label": "Open Metro",
                  "action_route": "METRO_MAP"
                }
              ],
              "ads": {
                "home_top": {
                  "id": "ad_home",
                  "slot": "home_top",
                  "title": "Promo",
                  "target_url": "https://example.com",
                  "media_url": "/api/ads/media/home_top_123.webp",
                  "width_px": 1080,
                  "height_px": 540,
                  "is_gif": false
                },
                "global_bottom": null
              }
            }
        """.trimIndent()

        val dto = json.decodeFromString<AppFeedResponseDto>(raw)
        assertEquals(4, dto.minSupportedVersionCode)
        assertEquals("https://new-api.example.com", dto.serverUrl)
        assertEquals("email us at mahalaxmiagencydelhi@gmail.com for quotes", dto.advertiseText)
        assertEquals(1, dto.announcements.size)
        assertEquals("METRO_MAP", dto.announcements.first().actionRoute)
        assertNotNull(dto.ads.homeTop)
        assertNull(dto.ads.globalBottom)

        val state = AppFeedUiState(baseServerUrl = "https://130-210-17-147.sslip.io/")
        assertEquals(
            "https://130-210-17-147.sslip.io/api/ads/media/home_top_123.webp",
            state.resolveMediaUrl(dto.ads.homeTop!!.mediaUrl),
        )
    }
}

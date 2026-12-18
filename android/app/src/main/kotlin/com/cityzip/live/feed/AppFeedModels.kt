package com.cityzip.live.feed

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val DEFAULT_ADVERTISE_TEXT = "email us at mahalaxmiagencydelhi@gmail.com for quotes"

@Serializable
data class AppAnnouncementDto(
    val id: String,
    val title: String,
    val message: String,
    val severity: String = "info",
    @SerialName("action_label") val actionLabel: String = "",
    @SerialName("action_route") val actionRoute: String = "",
    @SerialName("starts_at_ms") val startsAtMs: Long = 0L,
    @SerialName("ends_at_ms") val endsAtMs: Long = 0L,
    @SerialName("min_version_code") val minVersionCode: Int = 0,
    @SerialName("max_version_code") val maxVersionCode: Int = 0,
)

@Serializable
data class AppAdBannerDto(
    val id: String,
    val slot: String,
    val title: String,
    @SerialName("target_url") val targetUrl: String,
    @SerialName("media_filename") val mediaFilename: String = "",
    @SerialName("media_url") val mediaUrl: String,
    @SerialName("width_px") val widthPx: Int = 1080,
    @SerialName("height_px") val heightPx: Int = 540,
    @SerialName("is_gif") val isGif: Boolean = false,
)

@Serializable
data class AppAdSlotsDto(
    @SerialName("home_top") val homeTop: AppAdBannerDto? = null,
    @SerialName("global_bottom") val globalBottom: AppAdBannerDto? = null,
)

@Serializable
data class AppAdSlotConfigDto(
    val provider: String = "custom",
    @SerialName("admob_unit_id") val admobUnitId: String = "",
    @SerialName("admob_format") val admobFormat: String = "",
)

@Serializable
data class AppAdSlotConfigsDto(
    @SerialName("home_top") val homeTop: AppAdSlotConfigDto = AppAdSlotConfigDto(admobFormat = "native"),
    @SerialName("global_bottom") val globalBottom: AppAdSlotConfigDto = AppAdSlotConfigDto(admobFormat = "anchored_adaptive"),
)

@Serializable
data class AppFeedResponseDto(
    @SerialName("generated_at_ms") val generatedAtMs: Long = 0L,
    @SerialName("min_supported_version_code") val minSupportedVersionCode: Int = 0,
    @SerialName("advertise_text") val advertiseText: String = DEFAULT_ADVERTISE_TEXT,
    @SerialName("server_url") val serverUrl: String = "",
    val announcements: List<AppAnnouncementDto> = emptyList(),
    val ads: AppAdSlotsDto = AppAdSlotsDto(),
    @SerialName("ad_configs") val adConfigs: AppAdSlotConfigsDto = AppAdSlotConfigsDto(),
)

@Serializable
data class StoredAnnouncementRecord(
    val id: String,
    val title: String,
    val message: String,
    val severity: String = "info",
    val actionLabel: String = "",
    val actionRoute: String = "",
    val receivedAtMs: Long = 0L,
    val dismissed: Boolean = false,
)

data class AppFeedUiState(
    val isLoading: Boolean = false,
    val advertiseText: String = DEFAULT_ADVERTISE_TEXT,
    val minSupportedVersionCode: Int = 0,
    val serverUrlOverride: String = "",
    val activeAnnouncement: AppAnnouncementDto? = null,
    val announcementHistory: List<StoredAnnouncementRecord> = emptyList(),
    val homeTopAd: AppAdBannerDto? = null,
    val globalBottomAd: AppAdBannerDto? = null,
    val homeTopAdConfig: AppAdSlotConfigDto = AppAdSlotConfigDto(admobFormat = "native"),
    val globalBottomAdConfig: AppAdSlotConfigDto = AppAdSlotConfigDto(admobFormat = "anchored_adaptive"),
    val baseServerUrl: String = "",
    val lastFetchedMs: Long = 0L,
) {
    fun resolveMediaUrl(relativeOrAbsolute: String): String {
        val clean = relativeOrAbsolute.trim()
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        val base = baseServerUrl.trimEnd('/')
        if (base.isEmpty()) return clean
        return if (clean.startsWith('/')) "$base$clean" else "$base/$clean"
    }
}

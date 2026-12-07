package com.delhibus.live.telemetry

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TelemetryInstallProfileDto(
    @SerialName("install_id") val installId: String,
    @SerialName("app_version") val appVersion: String = "1.1",
    @SerialName("version_code") val versionCode: Int = 0,
    @SerialName("os_sdk") val osSdk: Int = 0,
    @SerialName("os_release") val osRelease: String = "",
    @SerialName("device_manufacturer") val deviceManufacturer: String = "",
    @SerialName("device_model") val deviceModel: String = "",
    @SerialName("app_language") val appLanguage: String = "SYSTEM",
    @SerialName("theme_mode") val themeMode: String = "SYSTEM",
    @SerialName("view_mode") val viewMode: String = "ROAD",
)

@Serializable
data class TelemetryEventDto(
    @SerialName("client_ts_ms") val clientTsMs: Long,
    @SerialName("session_id") val sessionId: String,
    @SerialName("event_name") val eventName: String,
    @SerialName("app_language") val appLanguage: String = "SYSTEM",
    val properties: Map<String, String> = emptyMap(),
)

@Serializable
data class TelemetryCrashDto(
    @SerialName("client_ts_ms") val clientTsMs: Long,
    @SerialName("app_version") val appVersion: String,
    @SerialName("version_code") val versionCode: Int,
    @SerialName("os_sdk") val osSdk: Int,
    @SerialName("os_release") val osRelease: String,
    @SerialName("device_model") val deviceModel: String,
    @SerialName("app_language") val appLanguage: String,
    val screen: String,
    @SerialName("is_fatal") val isFatal: Boolean,
    @SerialName("error_type") val errorType: String,
    @SerialName("error_message") val errorMessage: String,
    @SerialName("stack_trace") val stackTrace: String,
    val breadcrumbs: List<String> = emptyList(),
    val context: Map<String, String> = emptyMap(),
)

@Serializable
data class TelemetryBatchRequest(
    val profile: TelemetryInstallProfileDto,
    val events: List<TelemetryEventDto> = emptyList(),
    val crashes: List<TelemetryCrashDto> = emptyList(),
)

@Serializable
data class TelemetryBatchResponse(
    @SerialName("accepted_events") val acceptedEvents: Int = 0,
    @SerialName("accepted_crashes") val acceptedCrashes: Int = 0,
    val backend: String = "",
)

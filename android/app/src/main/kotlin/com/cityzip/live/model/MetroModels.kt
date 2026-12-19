package com.cityzip.live.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class MetroSchematicLineDto(
    @SerialName("chain_id") val chainId: String = "",
    @SerialName("line_key") val lineKey: String,
    val name: String,
    @SerialName("color_hex") val colorHex: String = "#0284C7",
    @SerialName("station_ids") val stationIds: List<String> = emptyList(),
    val points: List<List<Double>> = emptyList(),
)

@Immutable
@Serializable
data class MetroSchematicStationDto(
    @SerialName("stop_id") val stopId: String,
    val name: String,
    val x: Double,
    val y: Double,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    @SerialName("station_code") val stationCode: String = "",
    @SerialName("is_interchange") val isInterchange: Boolean = false,
    @SerialName("is_terminal") val isTerminal: Boolean = false,
    @SerialName("priority_tier") val priorityTier: Int = 3,
    @SerialName("label_anchor") val labelAnchor: Int = 0,
    val lines: List<MetroLineDto> = emptyList(),
)

@Immutable
@Serializable
data class MetroSchematicResponse(
    @SerialName("canvas_width") val canvasWidth: Double = 1000.0,
    @SerialName("canvas_height") val canvasHeight: Double = 1000.0,
    val lines: List<MetroSchematicLineDto> = emptyList(),
    val stations: List<MetroSchematicStationDto> = emptyList(),
)

@Immutable
@Serializable
data class MetroTimingScheduleDto(
    @SerialName("line_key") val lineKey: String,
    @SerialName("line_name") val lineName: String,
    @SerialName("color_hex") val colorHex: String = "#0284C7",
    @SerialName("weekday_first") val weekdayFirst: String = "--:--",
    @SerialName("weekday_last") val weekdayLast: String = "--:--",
    @SerialName("saturday_first") val saturdayFirst: String = "--:--",
    @SerialName("saturday_last") val saturdayLast: String = "--:--",
    @SerialName("sunday_holiday_first") val sundayHolidayFirst: String = "--:--",
    @SerialName("sunday_holiday_last") val sundayHolidayLast: String = "--:--",
    @SerialName("sunday_is_estimated") val sundayIsEstimated: Boolean = true,
)

@Immutable
@Serializable
data class MetroLineDirectionDto(
    @SerialName("line_key") val lineKey: String,
    @SerialName("line_name") val lineName: String,
    @SerialName("color_hex") val colorHex: String = "#0284C7",
    val terminals: List<String> = emptyList(),
)

@Immutable
@Serializable
data class MetroStationDetailsResponse(
    @SerialName("stop_id") val stopId: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    @SerialName("schematic_x") val schematicX: Double = 500.0,
    @SerialName("schematic_y") val schematicY: Double = 500.0,
    @SerialName("station_code") val stationCode: String = "",
    @SerialName("station_type") val stationType: String = "",
    @SerialName("commercial_name") val commercialName: String = "",
    @SerialName("is_interchange") val isInterchange: Boolean = false,
    @SerialName("wheelchair_accessible") val wheelchairAccessible: Boolean = false,
    @SerialName("lift_count") val liftCount: Int = 0,
    val lines: List<MetroLineDto> = emptyList(),
    @SerialName("line_directions") val lineDirections: List<MetroLineDirectionDto> = emptyList(),
    val timings: List<MetroTimingScheduleDto> = emptyList(),
    @SerialName("nearby_areas") val nearbyAreas: List<String> = emptyList(),
    val gates: List<MetroGateDto> = emptyList(),
    @SerialName("nearby_bus_stops") val nearbyBusStops: List<String> = emptyList(),
    @SerialName("nearby_feeders") val nearbyFeeders: List<LastMileFeederDto> = emptyList(),
)

@Immutable
@Serializable
data class MetroFareDto(
    @SerialName("standard_token_inr") val standardTokenInr: Double = 0.0,
    @SerialName("smart_card_inr") val smartCardInr: Double = 0.0,
    @SerialName("sunday_holiday_inr") val sundayHolidayInr: Double = 0.0,
    val breakdown: String = "",
    @SerialName("off_peak_note") val offPeakNote: String = "",
)

@Immutable
@Serializable
data class MetroJourneyStopDto(
    @SerialName("stop_id") val stopId: String,
    val name: String,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val x: Double = 500.0,
    val y: Double = 500.0,
    @SerialName("is_interchange") val isInterchange: Boolean = false,
    @SerialName("cumulative_minutes") val cumulativeMinutes: Int = 0,
    @SerialName("door_side") val doorSide: String? = null,
    @SerialName("door_side_confidence") val doorSideConfidence: Double? = null,
)

@Immutable
@Serializable
data class MetroDelayDto(
    @SerialName("station_id") val stationId: String = "",
    @SerialName("line_key") val lineKey: String = "",
    @SerialName("direction_headsign") val directionHeadsign: String = "",
    @SerialName("delay_note") val delayNote: String = "",
    val source: String = "audio_announcement",
    @SerialName("reported_at_ms") val reportedAtMs: Long = 0L,
)

@Immutable
@Serializable
data class MetroJourneyLegDto(
    val kind: String = "METRO",
    @SerialName("line_key") val lineKey: String,
    @SerialName("line_name") val lineName: String,
    @SerialName("color_hex") val colorHex: String = "#0284C7",
    @SerialName("direction_headsign") val directionHeadsign: String = "",
    @SerialName("is_out_of_system") val isOutOfSystem: Boolean = false,
    @SerialName("from_station_id") val fromStationId: String = "",
    @SerialName("from_station_name") val fromStationName: String = "",
    @SerialName("to_station_id") val toStationId: String = "",
    @SerialName("to_station_name") val toStationName: String = "",
    @SerialName("stops_count") val stopsCount: Int = 0,
    @SerialName("duration_minutes") val durationMinutes: Int = 0,
    @SerialName("distance_km") val distanceKm: Double = 0.0,
    val stops: List<MetroJourneyStopDto> = emptyList(),
    val polyline: List<List<Double>> = emptyList(),
    @SerialName("schematic_points") val schematicPoints: List<List<Double>> = emptyList(),
)

@Immutable
@Serializable
data class MetroJourneyRouteOptionDto(
    @SerialName("route_id") val routeId: String,
    val tag: String,
    @SerialName("total_minutes") val totalMinutes: Int = 0,
    @SerialName("stops_count") val stopsCount: Int = 0,
    @SerialName("interchanges_count") val interchangesCount: Int = 0,
    @SerialName("distance_km") val distanceKm: Double = 0.0,
    val fare: MetroFareDto = MetroFareDto(),
    val legs: List<MetroJourneyLegDto> = emptyList(),
)

@Immutable
@Serializable
data class MetroJourneyResponse(
    @SerialName("from_station") val fromStation: MetroStationDetailsResponse,
    @SerialName("to_station") val toStation: MetroStationDetailsResponse,
    val routes: List<MetroJourneyRouteOptionDto> = emptyList(),
    @SerialName("active_delays") val activeDelays: List<MetroDelayDto> = emptyList(),
    @SerialName("origin_label") val originLabel: String = "",
    @SerialName("dest_label") val destLabel: String = "",
    @SerialName("origin_walk_m") val originWalkM: Int = 0,
    @SerialName("dest_walk_m") val destWalkM: Int = 0,
    @SerialName("origin_entry_gate") val originEntryGate: MetroGateDto? = null,
    @SerialName("dest_exit_gate") val destExitGate: MetroGateDto? = null,
    @SerialName("fallback_notice") val fallbackNotice: String? = null,
    @SerialName("connector_suggestions") val connectorSuggestions: List<MetroSuggestionDto> = emptyList(),
    @SerialName("origin_feeders") val originFeeders: List<LastMileFeederDto> = emptyList(),
    @SerialName("dest_feeders") val destFeeders: List<LastMileFeederDto> = emptyList(),
)

@Immutable
@Serializable
data class MetroStationSearchResponse(
    val query: String = "",
    val stations: List<MetroStationDto> = emptyList(),
)

@Immutable
@Serializable
data class MetroNearbyStationsResponse(
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val stations: List<MetroStationDto> = emptyList(),
)

enum class MetroJourneyViewMode {
    TRACK,
    SIMPLIFIED_MAP,
    DELHI_MAP,
}

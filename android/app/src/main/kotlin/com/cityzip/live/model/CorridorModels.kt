package com.cityzip.live.model

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.cityzip.live.R
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class StopDto(
    @SerialName("stop_id") val stopId: String,
    @SerialName("stop_code") val stopCode: String = "",
    val name: String,
    val lat: Double,
    val lon: Double,
    @SerialName("towards_label") val towardsLabel: String = "",
    @SerialName("distance_from_user_m") val distanceFromUserM: Double? = null,
    @SerialName("distance_m") val distanceM: Double? = null,
    @SerialName("bearing_deg") val bearingDeg: Double? = null,
    @SerialName("road_dir") val roadDir: String = "",
)

@Immutable
@Serializable
data class FrequentStopEntry(
    val stop: StopDto,
    val count: Int,
    val lastUsedMs: Long,
)

@Immutable
@Serializable
data class DestinationInput(
    val query: String = "",
    val selectedStop: StopDto? = null,
)

@Immutable
@Serializable
data class SavedTripPair(
    val origin: StopDto,
    val dest: StopDto,
    val count: Int,
    val lastUsedMs: Long,
    val pinned: Boolean = false,
    val viaStop: StopDto? = null,
    val extraDests: List<StopDto> = emptyList(),
    val originLat: Double? = null,
    val originLon: Double? = null,
    val originKind: String? = null,
    val destLat: Double? = null,
    val destLon: Double? = null,
    val destKind: String? = null,
)

@Immutable
@Serializable
data class SelectedPlace(
    val label: String,
    val subtitle: String = "",
    val lat: Double,
    val lon: Double,
    val kind: String = "place",
)

@Immutable
@Serializable
data class PlaceTransitHintDto(
    @SerialName("stop_id") val stopId: String,
    val name: String,
    @SerialName("distance_m") val distanceM: Int? = null,
)

@Immutable
@Serializable
data class PlaceSearchItemDto(
    val kind: String = "place", // "bus_stop" | "metro_station" | "place"
    @SerialName("place_id") val placeId: String = "",
    @SerialName("stop_id") val stopId: String = "",
    val name: String = "",
    val subtitle: String = "",
    val category: String = "",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val source: String = "",
    @SerialName("towards_label") val towardsLabel: String = "",
    @SerialName("road_dir") val roadDir: String = "",
    @SerialName("stop_code") val stopCode: String = "",
    val lines: List<MetroLineDto> = emptyList(),
    @SerialName("station_code") val stationCode: String = "",
    @SerialName("is_interchange") val isInterchange: Boolean = false,
    @SerialName("matched_gate") val matchedGate: MetroGateDto? = null,
    @SerialName("matched_area") val matchedArea: String? = null,
    @SerialName("nearest_bus_stop") val nearestBusStop: PlaceTransitHintDto? = null,
    @SerialName("nearest_metro_station") val nearestMetroStation: PlaceTransitHintDto? = null,
)

@Immutable
@Serializable
data class PlaceSearchResponse(
    val query: String = "",
    val mode: String = "all",
    @SerialName("used_photon") val usedPhoton: Boolean = false,
    val results: List<PlaceSearchItemDto> = emptyList(),
)

@Immutable
@Serializable
data class AutoDirectionSwitchDto(
    @SerialName("original_stop_id") val originalStopId: String = "",
    @SerialName("original_stop_name") val originalStopName: String = "",
    @SerialName("original_road_dir") val originalRoadDir: String = "",
    @SerialName("selected_stop_id") val selectedStopId: String = "",
    @SerialName("selected_stop_name") val selectedStopName: String = "",
    @SerialName("selected_road_dir") val selectedRoadDir: String = "",
    @SerialName("distance_m") val distanceM: Int = 0,
    val side: String = "origin",
    val reason: String = "",
)

@Immutable
data class WatchedBusAlarm(
    val vehicleId: String,
    val routeId: String,
    val routeNumber: String,
    val targetStopName: String,
    val leadStops: Int = 1,
    val triggered: Boolean = false,
)

@Serializable
data class StopSearchResponse(
    val query: String,
    val stops: List<StopDto> = emptyList(),
)

@Serializable
data class NearbyStopsResponse(
    val lat: Double,
    val lon: Double,
    val stops: List<StopDto> = emptyList(),
)

@Serializable
data class ReachableStopsResponse(
    @SerialName("origin_stop_id") val originStopId: String = "",
    val stops: List<StopDto> = emptyList(),
)

@Immutable
@Serializable
data class CorridorStopDto(
    @SerialName("stop_id") val stopId: String,
    val name: String,
    @SerialName("distance_km") val distanceKm: Double,
    val lat: Double? = null,
    val lon: Double? = null,
)

@Immutable
@Serializable
data class ApproachingBusDto(
    @SerialName("vehicle_id") val vehicleId: String,
    @SerialName("route_id") val routeId: String,
    @SerialName("route_number") val routeNumber: String,
    @SerialName("agency_id") val agencyId: String = "",
    @SerialName("bus_type") val busType: String = "green_dtc",
    @SerialName("bus_type_label") val busTypeLabel: String = "",
    @SerialName("is_ac") val isAc: Boolean = false,
    @SerialName("fuel_type") val fuelType: String = "CNG",
    val headsign: String = "",
    @SerialName("last_stop_name") val lastStopName: String = "",
    @SerialName("destination_stop_name") val destinationStopName: String = "",
    @SerialName("distance_km") val distanceKm: Double,
    @SerialName("eta_minutes") val etaMinutes: Int,
    @SerialName("near_stop") val nearStop: String = "",
    @SerialName("last_ping_sec") val lastPingSec: Int = 0,
    @SerialName("is_electric") val isElectric: Boolean = false,
    @SerialName("avg_speed_mps") val avgSpeedMps: Double = 5.0,
    @SerialName("expected_distance_km") val expectedDistanceKm: Double? = null,
    @SerialName("expected_eta_minutes") val expectedEtaMinutes: Int? = null,
    @SerialName("expected_near_stop") val expectedNearStop: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
    @SerialName("expected_lat") val expectedLat: Double? = null,
    @SerialName("expected_lon") val expectedLon: Double? = null,
)

@Immutable
@Serializable
data class BusClusterDto(
    @SerialName("anchor_distance_km") val anchorDistanceKm: Double,
    val buses: List<ApproachingBusDto> = emptyList(),
)

@Immutable
@Serializable
data class InterchangeSuggestionDto(
    val stop: StopDto,
    @SerialName("leg1_route_count") val leg1RouteCount: Int = 0,
    @SerialName("leg2_route_count") val leg2RouteCount: Int = 0,
    @SerialName("extra_leg1_count") val extraLeg1Count: Int = 0,
    @SerialName("leg1_live_buses") val leg1LiveBuses: Int = 0,
    @SerialName("leg2_live_buses") val leg2LiveBuses: Int = 0,
    @SerialName("leg1_route_numbers") val leg1RouteNumbers: List<String> = emptyList(),
    @SerialName("leg2_route_numbers") val leg2RouteNumbers: List<String> = emptyList(),
    @SerialName("leg1_distance_km") val leg1DistanceKm: Double = 0.0,
    @SerialName("leg2_distance_km") val leg2DistanceKm: Double = 0.0,
)

@Serializable
data class InterchangeSuggestResponse(
    val error: String? = null,
    @SerialName("origin_stop_id") val originStopId: String = "",
    @SerialName("destination_query") val destinationQuery: String = "",
    val suggestions: List<InterchangeSuggestionDto> = emptyList(),
)

@Immutable
@Serializable
data class RoadCorridorDto(
    @SerialName("corridor_id") val corridorId: String,
    @SerialName("road_label") val roadLabel: String,
    @SerialName("route_numbers") val routeNumbers: List<String> = emptyList(),
    @SerialName("route_ids") val routeIds: List<String> = emptyList(),
    @SerialName("soonest_eta_min") val soonestEtaMin: Int? = null,
    @SerialName("corridor_stops") val corridorStops: List<CorridorStopDto> = emptyList(),
    @SerialName("approaching_buses") val approachingBuses: List<ApproachingBusDto> = emptyList(),
    @SerialName("bus_clusters") val busClusters: List<BusClusterDto> = emptyList(),
    @SerialName("corridor_kind") val corridorKind: String = "direct",
    @SerialName("interchange_stop") val interchangeStop: StopDto? = null,
    @SerialName("onward_route_numbers") val onwardRouteNumbers: List<String> = emptyList(),
    @SerialName("onward_live_buses_count") val onwardLiveBusesCount: Int = 0,
    @SerialName("corridor_polylines") val corridorPolylines: List<List<List<Double>>> = emptyList(),
)

@Immutable
@Serializable
data class MetroLineDto(
    @SerialName("line_key") val lineKey: String,
    val name: String,
    @SerialName("color_hex") val colorHex: String = "#0284C7",
)

@Immutable
@Serializable
data class MetroGateDto(
    @SerialName("gate_name") val gateName: String,
    val landmark: String = "",
    val lat: Double,
    val lon: Double,
    @SerialName("distance_m") val distanceM: Double? = null,
)

@Immutable
@Serializable
data class MetroStationDto(
    @SerialName("stop_id") val stopId: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    @SerialName("station_code") val stationCode: String = "",
    @SerialName("station_type") val stationType: String = "",
    @SerialName("is_interchange") val isInterchange: Boolean = false,
    @SerialName("distance_m") val distanceM: Double? = null,
    val lines: List<MetroLineDto> = emptyList(),
    @SerialName("best_gate") val bestGate: MetroGateDto? = null,
    @SerialName("gate_count") val gateCount: Int = 0,
    @SerialName("wheelchair_accessible") val wheelchairAccessible: Boolean = false,
    @SerialName("lift_count") val liftCount: Int = 0,
)

@Immutable
@Serializable
data class MetroLegDto(
    @SerialName("line_key") val lineKey: String,
    @SerialName("line_name") val lineName: String,
    @SerialName("color_hex") val colorHex: String = "#0284C7",
    @SerialName("from_station_id") val fromStationId: String = "",
    @SerialName("from_station_name") val fromStationName: String,
    @SerialName("to_station_id") val toStationId: String = "",
    @SerialName("to_station_name") val toStationName: String,
    @SerialName("stops_count") val stopsCount: Int = 0,
    @SerialName("duration_minutes") val durationMinutes: Int = 0,
)

@Immutable
@Serializable
data class MetroSuggestionDto(
    val kind: String = "bus_metro",
    @SerialName("transfer_bus_stop") val transferBusStop: StopDto? = null,
    @SerialName("exit_bus_stop") val exitBusStop: StopDto? = null,
    @SerialName("bus_route_numbers") val busRouteNumbers: List<String> = emptyList(),
    @SerialName("exit_bus_route_numbers") val exitBusRouteNumbers: List<String> = emptyList(),
    @SerialName("bus_live_count") val busLiveCount: Int = 0,
    @SerialName("exit_bus_live_count") val exitBusLiveCount: Int = 0,
    @SerialName("bus_distance_km") val busDistanceKm: Double = 0.0,
    @SerialName("exit_bus_distance_km") val exitBusDistanceKm: Double = 0.0,
    @SerialName("walk_to_metro_m") val walkToMetroM: Int = 0,
    @SerialName("walk_from_metro_m") val walkFromMetroM: Int = 0,
    @SerialName("entry_station") val entryStation: MetroStationDto,
    @SerialName("exit_station") val exitStation: MetroStationDto,
    @SerialName("metro_legs") val metroLegs: List<MetroLegDto> = emptyList(),
    @SerialName("metro_stops_count") val metroStopsCount: Int = 0,
    @SerialName("metro_minutes") val metroMinutes: Int = 0,
    @SerialName("metro_fare_estimate") val metroFareEstimate: MetroFareDto? = null,
    @SerialName("entry_feeders") val entryFeeders: List<LastMileFeederDto> = emptyList(),
    @SerialName("exit_feeders") val exitFeeders: List<LastMileFeederDto> = emptyList(),
    @SerialName("total_estimated_minutes") val totalEstimatedMinutes: Int = 0,
)

@Immutable
@Serializable
data class MetroNetworkLineDto(
    @SerialName("line_key") val lineKey: String,
    val name: String,
    @SerialName("color_hex") val colorHex: String,
    val points: List<List<Double>> = emptyList(),
)

@Immutable
@Serializable
data class MetroNetworkStationDto(
    @SerialName("stop_id") val stopId: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    @SerialName("station_code") val stationCode: String = "",
    @SerialName("station_type") val stationType: String = "",
    @SerialName("is_interchange") val isInterchange: Boolean = false,
    val lines: List<MetroLineDto> = emptyList(),
    val gates: List<MetroGateDto> = emptyList(),
    @SerialName("wheelchair_accessible") val wheelchairAccessible: Boolean = false,
    @SerialName("lift_count") val liftCount: Int = 0,
)

@Immutable
@Serializable
data class LastMileFeederDto(
    @SerialName("route_id") val routeId: String,
    val mode: String,
    @SerialName("hub_name") val hubName: String = "",
    @SerialName("long_name") val longName: String = "",
    @SerialName("service_hours") val serviceHours: String = "",
    @SerialName("headway_minutes") val headwayMinutes: Int = 5,
    @SerialName("nearest_stop_name") val nearestStopName: String = "",
    @SerialName("distance_m") val distanceM: Double = 0.0,
    @SerialName("stop_names") val stopNames: List<String> = emptyList(),
)

@Serializable
data class MetroNetworkResponse(
    val lines: List<MetroNetworkLineDto> = emptyList(),
    val stations: List<MetroNetworkStationDto> = emptyList(),
)

@Immutable
@Serializable
data class CorridorsResponse(
    val error: String? = null,
    val origin: StopDto? = null,
    @SerialName("alternate_origins") val alternateOrigins: List<StopDto> = emptyList(),
    val interchange: StopDto? = null,
    @SerialName("suggested_interchanges") val suggestedInterchanges: List<InterchangeSuggestionDto> = emptyList(),
    @SerialName("origin_metro") val originMetro: MetroStationDto? = null,
    @SerialName("dest_metro") val destMetro: MetroStationDto? = null,
    @SerialName("metro_suggestions") val metroSuggestions: List<MetroSuggestionDto> = emptyList(),
    @SerialName("origin_feeders") val originFeeders: List<LastMileFeederDto> = emptyList(),
    @SerialName("dest_feeders") val destFeeders: List<LastMileFeederDto> = emptyList(),
    @SerialName("auto_direction_switch") val autoDirectionSwitch: AutoDirectionSwitchDto? = null,
    @SerialName("no_direct_bus") val noDirectBus: Boolean = false,
    @SerialName("fallback_notice") val fallbackNotice: String? = null,
    @SerialName("destination_query") val destinationQuery: String = "",
    @SerialName("max_km") val maxKm: Double = 5.0,
    @SerialName("total_matching_routes") val totalMatchingRoutes: Int = 0,
    val corridors: List<RoadCorridorDto> = emptyList(),
)

@Immutable
@Serializable
data class RouteStopDetailDto(
    @SerialName("stop_id") val stopId: String,
    val name: String,
    val sequence: Int,
    @SerialName("distance_from_start_km") val distanceFromStartKm: Double,
    val state: String = "upcoming",
    @SerialName("is_current_stop") val isCurrentStop: Boolean = false,
    @SerialName("is_origin_stop") val isOriginStop: Boolean = false,
    @SerialName("is_destination_stop") val isDestinationStop: Boolean = false,
    @SerialName("is_last_stop") val isLastStop: Boolean = false,
)

@Immutable
@Serializable
data class VehicleDetailDto(
    @SerialName("vehicle_id") val vehicleId: String,
    @SerialName("is_electric") val isElectric: Boolean = false,
    @SerialName("bus_type") val busType: String = "green_dtc",
    @SerialName("bus_type_label") val busTypeLabel: String = "",
    @SerialName("is_ac") val isAc: Boolean = false,
    @SerialName("fuel_type") val fuelType: String = "CNG",
    @SerialName("current_stop_name") val currentStopName: String = "",
    @SerialName("current_stop_sequence") val currentStopSequence: Int? = null,
    @SerialName("distance_to_origin_km") val distanceToOriginKm: Double? = null,
    @SerialName("eta_minutes") val etaMinutes: Int? = null,
    @SerialName("last_ping_sec") val lastPingSec: Int = 0,
    @SerialName("avg_speed_mps") val avgSpeedMps: Double = 5.0,
    @SerialName("expected_current_stop_name") val expectedCurrentStopName: String = "",
    @SerialName("expected_current_stop_sequence") val expectedCurrentStopSequence: Int? = null,
    @SerialName("expected_distance_to_origin_km") val expectedDistanceToOriginKm: Double? = null,
    @SerialName("expected_eta_minutes") val expectedEtaMinutes: Int? = null,
)

@Immutable
@Serializable
data class RouteScheduleDto(
    @SerialName("first_bus_time") val firstBusTime: String = "",
    @SerialName("last_bus_time") val lastBusTime: String = "",
    @SerialName("avg_headway_min") val avgHeadwayMin: Int? = null,
    @SerialName("trip_count") val tripCount: Int = 0,
)

@Immutable
@Serializable
data class RouteActiveVehicleDto(
    @SerialName("vehicle_id") val vehicleId: String,
    @SerialName("bus_type") val busType: String = "green_dtc",
    @SerialName("bus_type_label") val busTypeLabel: String = "",
    @SerialName("is_ac") val isAc: Boolean = false,
    @SerialName("fuel_type") val fuelType: String = "CNG",
    @SerialName("current_stop_name") val currentStopName: String = "",
    @SerialName("current_stop_sequence") val currentStopSequence: Int? = null,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    @SerialName("last_ping_sec") val lastPingSec: Int = 0,
)

@Immutable
@Serializable
data class NearbyBusDto(
    @SerialName("vehicle_id") val vehicleId: String,
    @SerialName("route_id") val routeId: String,
    @SerialName("route_number") val routeNumber: String,
    @SerialName("agency_id") val agencyId: String = "",
    @SerialName("bus_type") val busType: String = "green_dtc",
    @SerialName("bus_type_label") val busTypeLabel: String = "",
    @SerialName("is_ac") val isAc: Boolean = false,
    @SerialName("fuel_type") val fuelType: String = "CNG",
    @SerialName("is_electric") val isElectric: Boolean = false,
    val headsign: String = "",
    @SerialName("first_stop_name") val firstStopName: String = "",
    @SerialName("last_stop_name") val lastStopName: String = "",
    @SerialName("near_stop") val nearStop: String = "",
    @SerialName("distance_m") val distanceM: Double = 0.0,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    @SerialName("last_ping_sec") val lastPingSec: Int = 0,
    @SerialName("avg_speed_mps") val avgSpeedMps: Double = 5.0,
)

@Serializable
data class NearbyBusesResponse(
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    @SerialName("radius_m") val radiusM: Double = 1000.0,
    @SerialName("total_nearby") val totalNearby: Int = 0,
    val buses: List<NearbyBusDto> = emptyList(),
)

@Immutable
@Serializable
data class RouteSearchItemDto(
    @SerialName("route_id") val routeId: String,
    @SerialName("route_number") val routeNumber: String,
    @SerialName("gtfs_name") val gtfsName: String = "",
    @SerialName("agency_id") val agencyId: String = "",
    @SerialName("bus_type") val busType: String = "green_dtc",
    @SerialName("bus_type_label") val busTypeLabel: String = "",
    @SerialName("is_ac") val isAc: Boolean = false,
    @SerialName("fuel_type") val fuelType: String = "CNG",
    @SerialName("first_stop_name") val firstStopName: String = "",
    @SerialName("last_stop_name") val lastStopName: String = "",
    @SerialName("stop_count") val stopCount: Int = 0,
    @SerialName("live_bus_count") val liveBusCount: Int = 0,
    @SerialName("reverse_route_id") val reverseRouteId: String? = null,
    val schedule: RouteScheduleDto? = null,
)

@Serializable
data class RouteSearchResponse(
    val query: String = "",
    val routes: List<RouteSearchItemDto> = emptyList(),
)

@Immutable
@Serializable
data class BusDetailsResponse(
    val error: String? = null,
    @SerialName("route_id") val routeId: String = "",
    @SerialName("route_number") val routeNumber: String = "",
    @SerialName("gtfs_name") val gtfsName: String = "",
    @SerialName("agency_id") val agencyId: String = "",
    @SerialName("route_desc") val routeDesc: String = "",
    val headsign: String = "",
    @SerialName("first_stop_name") val firstStopName: String = "",
    @SerialName("last_stop_name") val lastStopName: String = "",
    @SerialName("total_stops") val totalStops: Int = 0,
    @SerialName("reverse_route_id") val reverseRouteId: String? = null,
    val schedule: RouteScheduleDto? = null,
    val polyline: List<List<Double>> = emptyList(),
    @SerialName("active_vehicles") val activeVehicles: List<RouteActiveVehicleDto> = emptyList(),
    val vehicle: VehicleDetailDto? = null,
    val stops: List<RouteStopDetailDto> = emptyList(),
)

@Immutable
@Serializable
data class JourneyStopDto(
    @SerialName("stop_id") val stopId: String,
    val name: String,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val sequence: Int = 0,
    @SerialName("distance_from_origin_m") val distanceFromOriginM: Double = 0.0,
    val lineKey: String = "",
    val lineName: String = "",
    val colorHex: String = "",
    val directionHeadsign: String = "",
    val isInterchange: Boolean = false,
    val isWalkTransfer: Boolean = false,
    val doorSide: String? = null,
    val schematicX: Double = 0.0,
    val schematicY: Double = 0.0,
)

@Immutable
@Serializable
data class JourneyPolylinePointDto(
    val lat: Double,
    val lon: Double,
    @SerialName("dist_m") val distM: Double,
)

@Immutable
@Serializable
data class JourneyRouteOptionDto(
    @SerialName("route_id") val routeId: String,
    @SerialName("route_number") val routeNumber: String,
    val headsign: String = "",
    @SerialName("total_distance_m") val totalDistanceM: Double = 0.0,
    val stops: List<JourneyStopDto> = emptyList(),
    val polyline: List<JourneyPolylinePointDto> = emptyList(),
)

@Immutable
@Serializable
data class JourneyRouteResponse(
    val error: String? = null,
    @SerialName("origin_stop_id") val originStopId: String = "",
    @SerialName("destination_query") val destinationQuery: String = "",
    val routes: List<JourneyRouteOptionDto> = emptyList(),
)

enum class LiveTrackViewMode {
    ROAD,
    MAP,
}

enum class AppLanguage {
    SYSTEM,
    ENGLISH,
    HINDI,
}

enum class TransitMode {
    BUS,
    METRO,
}

enum class JourneyPositionSource {
    GPS,
    CELL_TOWER,
    AUDIO_ANNOUNCEMENT,
    DEAD_RECKONING,
    UNAVAILABLE,
}

enum class JourneyAlertMode(
    val level: Int,
    val shortLabel: String,
    val title: String,
    val description: String,
    @StringRes val shortLabelRes: Int,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
) {
    OFF(
        level = 0,
        shortLabel = "Off",
        title = "All alerts off",
        description = "No stop or destination alerts during your trip.",
        shortLabelRes = R.string.alert_mode_off_short,
        titleRes = R.string.alert_mode_off_title,
        descriptionRes = R.string.alert_mode_off_desc,
    ),
    DESTINATION_ONLY(
        level = 1,
        shortLabel = "Dest only",
        title = "Last 2 stops alert only",
        description = "Sound & vibration alerts only at your last 2 stops.",
        shortLabelRes = R.string.alert_mode_dest_short,
        titleRes = R.string.alert_mode_dest_title,
        descriptionRes = R.string.alert_mode_dest_desc,
    ),
    SILENT_EVERY_STOP(
        level = 2,
        shortLabel = "Silent",
        title = "Silent at every stop",
        description = "Quiet updates at every stop with no sound.",
        shortLabelRes = R.string.alert_mode_silent_short,
        titleRes = R.string.alert_mode_silent_title,
        descriptionRes = R.string.alert_mode_silent_desc,
    ),
    SILENT_STOPS_ALERT_DESTINATION(
        level = 3,
        shortLabel = "Smart",
        title = "Silent stops + Dest alert",
        description = "Quiet updates per stop, sound alert at last 2 stops.",
        shortLabelRes = R.string.alert_mode_smart_short,
        titleRes = R.string.alert_mode_smart_title,
        descriptionRes = R.string.alert_mode_smart_desc,
    ),
    ALERT_EVERY_STOP(
        level = 4,
        shortLabel = "All alerts",
        title = "Alert at every stop",
        description = "Sound & vibration alerts at every stop on route.",
        shortLabelRes = R.string.alert_mode_all_short,
        titleRes = R.string.alert_mode_all_title,
        descriptionRes = R.string.alert_mode_all_desc,
    );

    companion object {
        fun fromLevel(level: Int): JourneyAlertMode {
            return entries.firstOrNull { it.level == level } ?: ALERT_EVERY_STOP
        }
    }
}

@Immutable
data class JourneySummaryData(
    val routeNumber: String,
    val originName: String,
    val destinationName: String,
    val durationSec: Long,
    val distanceTraveledM: Double,
    val stopsCompleted: Int,
    val totalStops: Int,
    val arrivedAtDestination: Boolean,
    val towersMappedThisTrip: Int,
    val totalStoredTowers: Int,
    val cellStoreSizeBytes: Long,
    val transitMode: TransitMode = TransitMode.BUS,
    val destinationStopId: String = "",
    val destinationLat: Double = 0.0,
    val destinationLon: Double = 0.0,
    val metroStationDetails: MetroStationDetailsResponse? = null,
    val fareTokenInr: Double? = null,
    val fareSmartCardInr: Double? = null,
)

@Serializable
data class CellTowerSyncDto(
    val key: String,
    @SerialName("mean_lat") val meanLat: Double,
    @SerialName("mean_lon") val meanLon: Double,
    @SerialName("spread_radius_m") val spreadRadiusM: Double = 250.0,
    @SerialName("sample_count") val sampleCount: Int = 1,
    @SerialName("last_seen_ms") val lastSeenMs: Long = 0L,
    @SerialName("stop_ids") val stopIds: List<String> = emptyList(),
    val source: String = "gps",
)

@Serializable
data class CellTowerUploadRequest(
    val records: List<CellTowerSyncDto> = emptyList(),
)

@Serializable
data class CellTowerUploadResponse(
    val accepted: Int = 0,
    val rejected: Int = 0,
)

@Serializable
data class CellTowerByStopsResponse(
    val records: List<CellTowerSyncDto> = emptyList(),
)

@Immutable
@Serializable
data class StopEndContextResponse(
    @SerialName("stop_id") val stopId: String = "",
    val name: String = "",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    @SerialName("nearby_areas") val nearbyAreas: List<String> = emptyList(),
    @SerialName("nearby_bus_stops") val nearbyBusStops: List<String> = emptyList(),
    @SerialName("nearby_metro") val nearbyMetro: List<MetroStationDto> = emptyList(),
    @SerialName("nearby_feeders") val nearbyFeeders: List<LastMileFeederDto> = emptyList(),
)

@Serializable
data class MetroObservationSyncDto(
    @SerialName("station_id") val stationId: String,
    @SerialName("station_name") val stationName: String = "",
    @SerialName("line_key") val lineKey: String = "",
    @SerialName("direction_headsign") val directionHeadsign: String = "",
    @SerialName("door_side") val doorSide: String = "",
    @SerialName("delay_note") val delayNote: String = "",
    @SerialName("event_kind") val eventKind: String = "station_lock",
    @SerialName("cell_keys") val cellKeys: List<String> = emptyList(),
    val source: String = "audio_announcement",
    @SerialName("observed_at_ms") val observedAtMs: Long = 0L,
)

@Serializable
data class MetroObservationUploadRequest(
    val observations: List<MetroObservationSyncDto> = emptyList(),
)

@Serializable
data class PushTokenRegisterRequest(
    @SerialName("user_id") val userId: String,
    @SerialName("fcm_token") val fcmToken: String,
)

@Immutable
@Serializable
data class ScheduledBusAlertDto(
    val id: Long,
    @SerialName("user_id") val userId: String = "",
    @SerialName("route_id") val routeId: String,
    @SerialName("route_number") val routeNumber: String = "",
    val headsign: String = "",
    @SerialName("stop_id") val stopId: String,
    @SerialName("stop_name") val stopName: String = "",
    @SerialName("stop_sequence") val stopSequence: Int = 1,
    @SerialName("schedule_mode") val scheduleMode: String = "TOMORROW",
    @SerialName("days_mask") val daysMask: Int = 0,
    @SerialName("one_shot_date") val oneShotDate: String = "",
    @SerialName("window_start_min") val windowStartMin: Int = 480,
    @SerialName("window_end_min") val windowEndMin: Int = 540,
    @SerialName("stops_before") val stopsBefore: Int = 2,
    @SerialName("stop_after_first") val stopAfterFirst: Boolean = false,
    @SerialName("dismissed_date") val dismissedDate: String = "",
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("live_bus_count") val liveBusCount: Int = 0,
)

@Serializable
data class ScheduledBusAlertsResponse(
    val alerts: List<ScheduledBusAlertDto> = emptyList(),
    @SerialName("max_active") val maxActive: Int = 10,
)

@Serializable
data class ScheduledBusAlertCreateRequest(
    @SerialName("user_id") val userId: String,
    @SerialName("route_id") val routeId: String,
    @SerialName("stop_id") val stopId: String,
    @SerialName("schedule_mode") val scheduleMode: String,
    @SerialName("window_start_min") val windowStartMin: Int,
    @SerialName("window_end_min") val windowEndMin: Int,
    @SerialName("stops_before") val stopsBefore: Int,
    @SerialName("stop_after_first") val stopAfterFirst: Boolean,
)

@Serializable
data class ScheduledBusAlertCreateResponse(
    val ok: Boolean = false,
    val alert: ScheduledBusAlertDto? = null,
)

@Serializable
data class ScheduledBusAlertToggleRequest(
    @SerialName("user_id") val userId: String,
    @SerialName("is_active") val isActive: Boolean,
)

@Serializable
data class ScheduledBusAlertDismissRequest(
    @SerialName("user_id") val userId: String = "",
)

@Serializable
data class AppFeedbackQuotaDto(
    @SerialName("daily_used") val dailyUsed: Int = 0,
    @SerialName("daily_limit") val dailyLimit: Int = 2,
    @SerialName("daily_remaining") val dailyRemaining: Int = 2,
    @SerialName("monthly_used") val monthlyUsed: Int = 0,
    @SerialName("monthly_limit") val monthlyLimit: Int = 5,
    @SerialName("monthly_remaining") val monthlyRemaining: Int = 5,
)

@Serializable
data class AppFeedbackQuotaResponse(
    val ok: Boolean = false,
    val quota: AppFeedbackQuotaDto = AppFeedbackQuotaDto(),
)

@Serializable
data class AppFeedbackSubmitRequest(
    @SerialName("user_id") val userId: String,
    val name: String,
    val email: String = "",
    val phone: String = "",
    val message: String,
)

@Serializable
data class AppFeedbackSubmitResponse(
    val ok: Boolean = false,
    val quota: AppFeedbackQuotaDto = AppFeedbackQuotaDto(),
)

@Serializable
data class SimpleOkResponse(
    val ok: Boolean = false,
)

object SampleCorridorData {
    val previewResponse = CorridorsResponse(
        origin = StopDto(
            stopId = "2997",
            name = "Safdurjung Hospital / AIIMS",
            lat = 28.56725,
            lon = 77.20773,
            towardsLabel = "Towards INA / Kashmere Gate",
            distanceFromUserM = 34.0,
        ),
        alternateOrigins = listOf(
            StopDto(
                stopId = "3004",
                name = "AIIMS / Safdurjung Hospital",
                lat = 28.56698,
                lon = 77.20795,
                towardsLabel = "Towards IIT / Mehrauli",
                distanceFromUserM = 48.0,
            )
        ),
        destinationQuery = "Kashmere Gate",
        maxKm = 5.0,
        totalMatchingRoutes = 3,
        corridors = listOf(
            RoadCorridorDto(
                corridorId = "road_0",
                roadLabel = "via Mothers Intl School → Yusuf Sarai",
                routeNumbers = listOf("502", "605"),
                routeIds = listOf("502DOWN", "605DOWN"),
                soonestEtaMin = 2,
                corridorStops = listOf(
                    CorridorStopDto("s1", "Mothers Intl School", 4.35),
                    CorridorStopDto("s2", "IIT Gate", 3.25),
                    CorridorStopDto("s3", "Hauz Khas", 2.30),
                    CorridorStopDto("s4", "Green Park", 1.35),
                    CorridorStopDto("s5", "Yusuf Sarai", 0.65),
                ),
                approachingBuses = listOf(
                    ApproachingBusDto("DL51EV3158", "502DOWN", "502", "DTC", "blue_electric", "DTC Electric Bus", true, "Electric", "ISBT Kashmere Gate", "ISBT Kashmere Gate City Bus Terminal", "ISBT Kashmere Gate", 3.10, 11, "IIT Gate", 9, true),
                    ApproachingBusDto("DL1PD7516", "502DOWN", "502", "DIMTS", "orange_cluster", "Cluster Orange Bus", false, "CNG", "ISBT Kashmere Gate", "ISBT Kashmere Gate City Bus Terminal", "ISBT Kashmere Gate", 1.30, 5, "Green Park", 14, false),
                    ApproachingBusDto("DL51GD9102", "605DOWN", "605", "DTC", "green_devi", "DEVI Electric Mini Bus", true, "Electric", "ISBT Kashmere Gate", "ISBT Kashmere Gate City Bus Terminal", "ISBT Kashmere Gate", 1.20, 4, "Green Park", 7, true),
                    ApproachingBusDto("DL51EV2044", "502DOWN", "502", "DTC", "blue_electric", "DTC Electric Bus", true, "Electric", "ISBT Kashmere Gate", "ISBT Kashmere Gate City Bus Terminal", "ISBT Kashmere Gate", 0.35, 2, "Yusuf Sarai", 5, true),
                ),
                busClusters = emptyList(),
            ),
        ),
    )
}

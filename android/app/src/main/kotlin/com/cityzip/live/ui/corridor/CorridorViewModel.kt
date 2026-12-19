package com.cityzip.live.ui.corridor

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cityzip.live.KEY_APP_LANGUAGE
import com.cityzip.live.R
import com.cityzip.live.localizedFor
import com.cityzip.live.location.CellStoreStats
import com.cityzip.live.location.CellTowerScanner
import com.cityzip.live.location.CellTowerStore
import com.cityzip.live.location.CellTowerSyncWorker
import com.cityzip.live.location.GpsFix
import com.cityzip.live.location.JourneyPositionEstimator
import com.cityzip.live.location.LocationHelper
import com.cityzip.live.model.AppLanguage
import com.cityzip.live.model.ApproachingBusDto
import com.cityzip.live.model.BusDetailsResponse
import com.cityzip.live.model.CorridorsResponse
import com.cityzip.live.model.DestinationInput
import com.cityzip.live.model.FrequentStopEntry
import com.cityzip.live.model.JourneyAlertMode
import com.cityzip.live.model.JourneyRouteOptionDto
import com.cityzip.live.model.JourneySummaryData
import com.cityzip.live.model.LiveTrackViewMode
import com.cityzip.live.model.MetroJourneyRouteOptionDto
import com.cityzip.live.model.MetroJourneyViewMode
import com.cityzip.live.model.MetroNetworkResponse
import com.cityzip.live.model.MetroStationDetailsResponse
import com.cityzip.live.model.NearbyBusDto
import com.cityzip.live.model.PlaceSearchItemDto
import com.cityzip.live.model.RouteSearchItemDto
import com.cityzip.live.model.RouteStopDetailDto
import com.cityzip.live.model.SavedTripPair
import com.cityzip.live.model.ScheduledBusAlertCreateRequest
import com.cityzip.live.model.ScheduledBusAlertDto
import com.cityzip.live.model.SelectedPlace
import com.cityzip.live.model.StopDto
import com.cityzip.live.model.StopEndContextResponse
import com.cityzip.live.model.TransitMode
import com.cityzip.live.model.WatchedBusAlarm
import com.cityzip.live.ui.metro.metroRouteToJourneyRouteOption
import com.cityzip.live.network.CityZipApiClient
import com.cityzip.live.notifications.ActiveJourneySession
import com.cityzip.live.notifications.BusAlarmNotifier
import com.cityzip.live.notifications.BusArrivalWatchService
import com.cityzip.live.notifications.BusWatchBridge
import com.cityzip.live.notifications.JourneySessionBridge
import com.cityzip.live.notifications.JourneyTrackingService
import com.cityzip.live.notifications.PushTokenRegistrar
import com.cityzip.live.notifications.evaluateBusDetailsForAlarm
import com.cityzip.live.notifications.evaluateCorridorBusForAlarm
import com.cityzip.live.telemetry.TelemetryManager
import com.cityzip.live.ui.theme.AppThemeMode
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

enum class AppStep {
    HOME,
    ROUTE_SETUP,
    MAIN_TRACK,
    NEARBY_BUSES_MAP,
    ROUTE_SEARCH,
    ROUTE_DETAILS,
    ROUTE_MAP,
    JOURNEY_PLANNER,
    JOURNEY_TRACK,
    JOURNEY_END,
    METRO_MAP,
    METRO_STATION_DETAILS,
    METRO_JOURNEY_PLANNER,
    METRO_JOURNEY_RESULT,
    SCHEDULE_BUS_ALERT,
    HELP_AND_COMPLAINTS,
    APP_FEEDBACK,
}

enum class SetupField {
    START,
    DESTINATION,
    GPS_NEARBY,
}

@Immutable
data class CorridorUiState(
    val serverUrl: String = DEFAULT_SERVER_URL,
    val step: AppStep = AppStep.HOME,
    val journeyReturnStep: AppStep = AppStep.MAIN_TRACK,
    val metroStationReturnStep: AppStep = AppStep.METRO_MAP,
    val activeSetupField: SetupField? = null,
    val activeDestIndex: Int = 0,
    val isServerUnavailable: Boolean = false,
    val isCheckingConnection: Boolean = false,
    // Route Setup (Start + Destination + optional Multiple Destinations)
    val originInputQuery: String = "",
    val selectedOriginStop: StopDto? = null,
    val originGpsStops: List<StopDto> = emptyList(),
    val originSearchResults: List<StopDto> = emptyList(),
    val originPlaceResults: List<PlaceSearchItemDto> = emptyList(),
    val selectedOriginPlace: SelectedPlace? = null,
    val frequentOriginOptions: List<StopDto> = emptyList(),
    val quickTrips: List<SavedTripPair> = emptyList(),
    val reverseLastTrip: SavedTripPair? = null,
    val isFetchingGps: Boolean = false,
    val isOriginGpsResultsVisible: Boolean = false,
    val isOriginSearching: Boolean = false,
    val gpsFix: GpsFix? = null,
    val hasLocationPermission: Boolean = false,
    val destQuery: String = "",
    val selectedDestStop: StopDto? = null,
    val selectedDestPlace: SelectedPlace? = null,
    val destPlaceResults: List<PlaceSearchItemDto> = emptyList(),
    val viaStopId: String? = null,
    val extraDestinations: List<DestinationInput> = emptyList(),
    val nearbyDestStops: List<StopDto> = emptyList(),
    val reachableDestStops: List<StopDto> = emptyList(),
    val isLoadingReachableDests: Boolean = false,
    val destSearchResults: List<StopDto> = emptyList(),
    val frequentDestOptions: List<StopDto> = emptyList(),
    val isDestTypingActive: Boolean = false,
    val isDestSearching: Boolean = false,
    // Main Track & Live Polling
    val maxKm: Float = 7f,
    val corridors: CorridorsResponse? = null,
    val corridorDestinationLabels: Map<String, List<String>> = emptyMap(),
    val routeIdToDestinations: Map<String, List<DestinationInput>> = emptyMap(),
    val isLoading: Boolean = false,
    val isReconnecting: Boolean = false,
    val errorMessage: String? = null,
    val lastUpdatedLabel: String = "",
    val lastPollWallMs: Long = 0L,
    val themeMode: AppThemeMode = AppThemeMode.LIGHT,
    val appLanguage: AppLanguage = AppLanguage.ENGLISH,
    val journeyAlertMode: JourneyAlertMode = JourneyAlertMode.ALERT_EVERY_STOP,
    val useExpectedBusLocation: Boolean = true,
    val defaultTrackViewMode: LiveTrackViewMode = LiveTrackViewMode.ROAD,
    val activeTrackViewMode: LiveTrackViewMode = LiveTrackViewMode.ROAD,
    val floatingBubbleEnabled: Boolean = false,
    val autoStartBubbleOnJourney: Boolean = true,
    val metroMicListenerEnabled: Boolean = true,
    val defaultMetroViewMode: MetroJourneyViewMode = MetroJourneyViewMode.TRACK,
    val defaultDelhiMap3dNav: Boolean = true,
    val preArrivalAlertLeadSec: Int = 35,
    val showSettingsScreen: Boolean = false,
    val showAboutScreen: Boolean = false,
    // Bus Detail Drawer & Arrival Alarm
    val selectedBus: ApproachingBusDto? = null,
    val busDetails: BusDetailsResponse? = null,
    val isLoadingBusDetails: Boolean = false,
    val busDetailsError: String? = null,
    val watchedAlarm: WatchedBusAlarm? = null,
    // Live Journey Mode & End Summary
    val journeyRouteOptions: List<JourneyRouteOptionDto> = emptyList(),
    val selectedJourneyRouteId: String? = null,
    val isLoadingJourneyRoute: Boolean = false,
    val journeyError: String? = null,
    val activeJourneySession: ActiveJourneySession? = null,
    val destPreAlertEnabled: Boolean = false,
    val journeySummary: JourneySummaryData? = null,
    val busEndContext: StopEndContextResponse? = null,
    val isLoadingBusEndContext: Boolean = false,
    val isChangeJourneyStopSheetOpen: Boolean = false,
    val journeyChangeStopQuery: String = "",
    val journeyChangeStopSearchResults: List<StopDto> = emptyList(),
    val isSearchingJourneyStops: Boolean = false,
    val journeyCurrentRouteFullStops: List<RouteStopDetailDto> = emptyList(),
    val journeyReachableStopsFromCurrent: List<StopDto> = emptyList(),
    val isLoadingJourneyChangeOptions: Boolean = false,
    val isUpdatingJourneyRoute: Boolean = false,
    val journeyChangeRouteError: String? = null,
    val cellStoreStats: CellStoreStats = CellStoreStats(0, 0L),
    val metroNetwork: MetroNetworkResponse? = null,
    val showMetroOverlayOnMap: Boolean = true,
    // Tile 2: Buses Near You Map
    val nearbyBuses: List<NearbyBusDto> = emptyList(),
    val nearbyBusesRadiusM: Int = 5000,
    val nearbyBusesFilter: String = "ALL",
    val nearbyCenterLat: Double? = null,
    val nearbyCenterLon: Double? = null,
    val nearbyCenterLabel: String = "",
    val nearbyMapZoomedOut: Boolean = false,
    val isViewportPanMode: Boolean = false,
    val nearbyRecenterSeq: Int = 0,
    val isLoadingNearbyBuses: Boolean = false,
    val nearbyBusesError: String? = null,
    val selectedNearbyBus: NearbyBusDto? = null,
    val selectedNearbyBusDetails: BusDetailsResponse? = null,
    // Tile 3: Bus Route Search & Details
    val routeSearchQuery: String = "",
    val routeSearchResults: List<RouteSearchItemDto> = emptyList(),
    val isSearchingRoutes: Boolean = false,
    val selectedRouteDetails: BusDetailsResponse? = null,
    val focusedRouteMapVehicleId: String? = null,
    val routeMapReturnStep: AppStep = AppStep.ROUTE_DETAILS,
    val isLoadingRouteDetails: Boolean = false,
    val routeDetailsError: String? = null,
    // Scheduled Bus Arrival Push Alerts
    val scheduledAlerts: List<ScheduledBusAlertDto> = emptyList(),
    val scheduledAlertsMaxActive: Int = 10,
    val isLoadingScheduledAlerts: Boolean = false,
    val isSavingScheduledAlert: Boolean = false,
    val scheduledAlertError: String? = null,
    val scheduledAlertSuccess: String? = null,
    val scheduleAlertDraftRouteDetails: BusDetailsResponse? = null,
    val scheduleAlertDraftPreselectedStopId: String? = null,
    val scheduleAlertReturnStep: AppStep = AppStep.ROUTE_DETAILS,
)

private const val PREFS_NAME = "delhi_bus_prefs"
private const val KEY_SERVER_URL = "server_url"
private const val KEY_MIGRATED_RENDER = "migrated_render_v1"
private const val KEY_MIGRATED_OCI = "migrated_oci_v1"
private const val KEY_FREQ_ORIGINS = "freq_origins_v1"
private const val KEY_FREQ_DESTS = "freq_dests_v1"
private const val KEY_TRIP_PAIRS = "trip_pairs_v1"
private const val KEY_THEME_MODE = "theme_mode_v1"
private const val KEY_JOURNEY_ALERT_MODE = "journey_alert_mode_v1"
private const val KEY_DEST_PRE_ALERT_ENABLED = "journey_dest_pre_alert_v1"
private const val KEY_USE_EXPECTED_BUS_LOCATION = "use_expected_bus_location_v1"
private const val KEY_DEFAULT_TRACK_VIEW_MODE = "default_track_view_mode_v1"
private const val KEY_FLOATING_BUBBLE_ENABLED = "floating_bubble_enabled_v1"
private const val KEY_AUTO_START_BUBBLE = "auto_start_bubble_v1"
private const val KEY_METRO_MIC_LISTENER = "metro_mic_listener_v1"
private const val KEY_DEFAULT_METRO_VIEW_MODE = "default_metro_view_mode_v1"
private const val KEY_DEFAULT_DELHI_MAP_3D = "default_delhi_map_3d_v1"
private const val KEY_PRE_ARRIVAL_ALERT_LEAD_SEC = "pre_arrival_lead_sec_v1"
const val DEFAULT_SERVER_URL = "https://130-210-17-147.sslip.io"
private const val POLL_INTERVAL_MS = 8_000L

class CorridorViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val api = CityZipApiClient()
    private val json = Json { ignoreUnknownKeys = true }
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private var freqOrigins: MutableList<FrequentStopEntry> = loadList(KEY_FREQ_ORIGINS)
    private var freqDests: MutableList<FrequentStopEntry> = loadList(KEY_FREQ_DESTS)
    private var tripPairs: MutableList<SavedTripPair> = loadList(KEY_TRIP_PAIRS)

    private val _uiState = MutableStateFlow(
        buildInitialUiState(
            serverUrl = resolveInitialServerUrl(),
            hasPermission = LocationHelper.hasLocationPermission(application),
        )
    )
    val uiState: StateFlow<CorridorUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var originSearchJob: Job? = null
    private var destSearchJob: Job? = null
    private var reachableDestJob: Job? = null
    private var detailsJob: Job? = null
    private var journeyLoadJob: Job? = null
    private var journeyChangeOptionsJob: Job? = null
    private var journeyChangeSearchJob: Job? = null
    private var journeyChangeRouteJob: Job? = null
    private var metroNetworkJob: Job? = null
    private var nearbyBusesJob: Job? = null
    private var routeSearchJob: Job? = null
    private var routeDetailsJob: Job? = null
    private var routeMapPollingJob: Job? = null

    init {
        _uiState.value.selectedOriginStop?.let { stop ->
            if (stop.lat != 0.0 && stop.lon != 0.0) {
                fetchNearbyStopsAround(stop.lat, stop.lon, updateOriginGpsList = false)
            }
        }
        refreshCellStoreStats()
        runCatching { CellTowerSyncWorker.ensureDailySchedule(application) }
        checkServerConnectivity()
        startForegroundCellCollector()

        viewModelScope.launch {
            JourneySessionBridge.activeSession.collect { session ->
                _uiState.update { state ->
                    state.copy(
                        activeJourneySession = session,
                        cellStoreStats = session?.cellStoreStats ?: state.cellStoreStats,
                    )
                }
            }
        }

        viewModelScope.launch {
            JourneySessionBridge.completedSummary.collect { summary ->
                if (summary != null) {
                    _uiState.update {
                        it.copy(
                            journeySummary = summary,
                            busEndContext = null,
                            step = AppStep.JOURNEY_END,
                            cellStoreStats = CellStoreStats(summary.totalStoredTowers, summary.cellStoreSizeBytes),
                        )
                    }
                    if (summary.transitMode == TransitMode.BUS) {
                        fetchBusEndContext(summary)
                    }
                }
            }
        }

        viewModelScope.launch {
            BusWatchBridge.alarmState.collect { alarm ->
                _uiState.update { it.copy(watchedAlarm = alarm) }
            }
        }
    }

    private fun resolveInitialServerUrl(): String {
        val migratedOci = prefs.getBoolean(KEY_MIGRATED_OCI, false)
        val saved = prefs.getString(KEY_SERVER_URL, null)?.trim()?.trimEnd('/').orEmpty()
        if (migratedOci && saved.startsWith("https://")) {
            return saved
        }
        prefs.edit()
            .putBoolean(KEY_MIGRATED_RENDER, true)
            .putBoolean(KEY_MIGRATED_OCI, true)
            .putString(KEY_SERVER_URL, DEFAULT_SERVER_URL)
            .apply()
        return DEFAULT_SERVER_URL
    }

    fun applyRemoteServerUrlOverride(rawUrl: String) {
        val clean = rawUrl.trim().trimEnd('/')
        if (!clean.startsWith("https://") || clean == _uiState.value.serverUrl) return
        prefs.edit().putString(KEY_SERVER_URL, clean).apply()
        _uiState.update { it.copy(serverUrl = clean) }
        checkServerConnectivity()
    }

    private fun resolveThemeMode(): AppThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, null) ?: return AppThemeMode.LIGHT
        return runCatching { AppThemeMode.valueOf(raw) }.getOrDefault(AppThemeMode.LIGHT)
    }

    private fun resolveAppLanguage(): AppLanguage {
        val raw = prefs.getString(KEY_APP_LANGUAGE, null) ?: return AppLanguage.ENGLISH
        return runCatching { AppLanguage.valueOf(raw) }.getOrDefault(AppLanguage.ENGLISH)
    }

    private fun lCtx(): Context = getApplication<Application>().localizedFor(_uiState.value.appLanguage)

    private fun resolveJourneyAlertMode(): JourneyAlertMode {
        val level = prefs.getInt(KEY_JOURNEY_ALERT_MODE, JourneyAlertMode.ALERT_EVERY_STOP.level)
        return JourneyAlertMode.fromLevel(level)
    }

    private fun resolveUseExpectedBusLocation(): Boolean {
        return prefs.getBoolean(KEY_USE_EXPECTED_BUS_LOCATION, true)
    }

    private fun resolveDefaultTrackViewMode(): LiveTrackViewMode {
        val raw = prefs.getString(KEY_DEFAULT_TRACK_VIEW_MODE, null) ?: return LiveTrackViewMode.ROAD
        return runCatching { LiveTrackViewMode.valueOf(raw) }.getOrDefault(LiveTrackViewMode.ROAD)
    }

    private fun resolveDefaultMetroViewMode(): MetroJourneyViewMode {
        val raw = prefs.getString(KEY_DEFAULT_METRO_VIEW_MODE, null) ?: return MetroJourneyViewMode.TRACK
        return runCatching { MetroJourneyViewMode.valueOf(raw) }.getOrDefault(MetroJourneyViewMode.TRACK)
    }

    private fun buildInitialUiState(serverUrl: String, hasPermission: Boolean): CorridorUiState {
        val defaultViewMode = resolveDefaultTrackViewMode()
        return CorridorUiState(
            serverUrl = serverUrl,
            hasLocationPermission = hasPermission,
            frequentOriginOptions = freqOrigins.take(3).map { it.stop },
            quickTrips = sortedTripPairs(),
            reverseLastTrip = computeReverseTrip(),
            frequentDestOptions = freqDests.take(3).map { it.stop },
            themeMode = resolveThemeMode(),
            appLanguage = resolveAppLanguage(),
            journeyAlertMode = resolveJourneyAlertMode(),
            destPreAlertEnabled = false,
            useExpectedBusLocation = resolveUseExpectedBusLocation(),
            defaultTrackViewMode = defaultViewMode,
            activeTrackViewMode = defaultViewMode,
            floatingBubbleEnabled = prefs.getBoolean(KEY_FLOATING_BUBBLE_ENABLED, false),
            autoStartBubbleOnJourney = prefs.getBoolean(KEY_AUTO_START_BUBBLE, true),
            metroMicListenerEnabled = prefs.getBoolean(KEY_METRO_MIC_LISTENER, true),
            defaultMetroViewMode = resolveDefaultMetroViewMode(),
            defaultDelhiMap3dNav = prefs.getBoolean(KEY_DEFAULT_DELHI_MAP_3D, true),
            preArrivalAlertLeadSec = prefs.getInt(KEY_PRE_ARRIVAL_ALERT_LEAD_SEC, 35).coerceIn(15, 90),
        )
    }

    private fun isConnectivityFailure(exc: Throwable): Boolean {
        if (exc !is IOException) return false
        val msg = exc.message.orEmpty()
        if (msg.startsWith("HTTP 4")) return false
        return true
    }

    private fun extractHttpErrorDetail(exc: Throwable): String? {
        val msg = exc.message.orEmpty()
        if (!msg.startsWith("HTTP 4")) return null
        val body = msg.substringAfter(": ", "").trim()
        if (body.isEmpty()) return null
        return runCatching {
            json.parseToJsonElement(body).jsonObject["detail"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: body.takeIf { !it.startsWith("{") }
    }

    fun checkServerConnectivity() {
        viewModelScope.launch {
            try {
                val ok = api.ping(_uiState.value.serverUrl)
                _uiState.update {
                    it.copy(
                        isServerUnavailable = !ok,
                        isCheckingConnection = false,
                    )
                }
            } catch (e: Exception) {
                if (isConnectivityFailure(e)) {
                    _uiState.update {
                        it.copy(
                            isServerUnavailable = true,
                            isCheckingConnection = false,
                        )
                    }
                } else {
                    _uiState.update { it.copy(isCheckingConnection = false) }
                }
            }
        }
    }

    fun retryServerConnection() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingConnection = true, errorMessage = null) }
            try {
                val ok = api.ping(_uiState.value.serverUrl)
                if (!ok) {
                    _uiState.update { it.copy(isServerUnavailable = true, isCheckingConnection = false) }
                    return@launch
                }
                _uiState.update { it.copy(isServerUnavailable = false, isCheckingConnection = false, errorMessage = null) }
                val st = _uiState.value
                when (st.step) {
                    AppStep.HOME -> Unit
                    AppStep.ROUTE_SETUP,
                    AppStep.JOURNEY_PLANNER -> {
                        st.selectedOriginStop?.let { fetchReachableDestinationsFor(it.stopId) }
                        if (st.hasLocationPermission && st.originGpsStops.isEmpty()) {
                            fetchViaGps(autoSelectIfEmpty = true, showResults = false)
                        }
                    }
                    AppStep.MAIN_TRACK -> restartPolling()
                    AppStep.NEARBY_BUSES_MAP -> restartNearbyBusesPolling()
                    AppStep.ROUTE_SEARCH -> onRouteSearchQueryChanged(st.routeSearchQuery)
                    AppStep.ROUTE_MAP -> restartRouteMapPolling()
                    AppStep.ROUTE_DETAILS,
                    AppStep.JOURNEY_TRACK,
                    AppStep.JOURNEY_END,
                    AppStep.METRO_MAP,
                    AppStep.METRO_STATION_DETAILS,
                    AppStep.METRO_JOURNEY_PLANNER,
                    AppStep.METRO_JOURNEY_RESULT,
                    AppStep.SCHEDULE_BUS_ALERT,
                    AppStep.HELP_AND_COMPLAINTS,
                    AppStep.APP_FEEDBACK -> Unit
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isServerUnavailable = true, isCheckingConnection = false) }
            }
        }
    }

    private fun sortedTripPairs(): List<SavedTripPair> {
        return tripPairs
            .sortedWith(
                compareByDescending<SavedTripPair> { it.pinned }
                    .thenByDescending { it.count }
                    .thenByDescending { it.lastUsedMs }
            )
            .take(5)
    }

    private fun computeReverseTrip(): SavedTripPair? {
        val latest = tripPairs.maxByOrNull { it.lastUsedMs } ?: return null
        if (latest.origin.name.equals(latest.dest.name, ignoreCase = true)) return null
        return SavedTripPair(
            origin = latest.dest,
            dest = latest.origin,
            count = 1,
            lastUsedMs = latest.lastUsedMs,
            pinned = false,
        )
    }

    fun onLocationPermissionResult(granted: Boolean, autoFetchIfEmpty: Boolean = true) {
        _uiState.update { it.copy(hasLocationPermission = granted) }
        if (granted && autoFetchIfEmpty) {
            fetchViaGps(autoSelectIfEmpty = true, showResults = false)
        }
    }

    fun fetchViaGps(autoSelectIfEmpty: Boolean = false, showResults: Boolean = !autoSelectIfEmpty) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isFetchingGps = true,
                    isOriginGpsResultsVisible = if (showResults) true else it.isOriginGpsResultsVisible,
                    activeSetupField = if (showResults) SetupField.GPS_NEARBY else it.activeSetupField,
                    errorMessage = null,
                )
            }
            val ctx = getApplication<Application>()
            val fix = LocationHelper.fetchCurrentLocation(ctx)
            if (fix == null) {
                TelemetryManager.trackEvent("gps_nearest_stop", mapOf("success" to "false"))
                _uiState.update {
                    it.copy(
                        isFetchingGps = false,
                        errorMessage = if (autoSelectIfEmpty) null else lCtx().getString(R.string.err_turn_on_gps),
                    )
                }
                return@launch
            }
            TelemetryManager.trackEvent("gps_nearest_stop", mapOf("success" to "true"))
            _uiState.update { it.copy(gpsFix = fix) }
            fetchNearbyStopsAround(
                lat = fix.lat,
                lon = fix.lon,
                updateOriginGpsList = true,
                autoSelectOrigin = false,
            )
        }
    }

    fun dismissOriginGpsResults() {
        _uiState.update {
            it.copy(
                isOriginGpsResultsVisible = false,
                activeSetupField = if (it.activeSetupField == SetupField.GPS_NEARBY) null else it.activeSetupField,
                errorMessage = null,
            )
        }
    }

    fun setActiveSetupField(field: SetupField?, destIndex: Int = 0) {
        _uiState.update {
            it.copy(
                activeSetupField = field,
                activeDestIndex = if (field == SetupField.DESTINATION) destIndex else 0,
                isOriginGpsResultsVisible = field == SetupField.GPS_NEARBY,
                errorMessage = null,
            )
        }
        if (field == SetupField.DESTINATION) {
            val orig = _uiState.value.selectedOriginStop
            if (orig != null && _uiState.value.reachableDestStops.isEmpty() && !_uiState.value.isLoadingReachableDests) {
                fetchReachableDestinationsFor(orig.stopId)
            }
        }
    }

    fun swapOriginAndDestination() {
        val st = _uiState.value
        val curOrig = st.selectedOriginStop
        val curDest = st.selectedDestStop
        val newOrigQuery = curDest?.name ?: st.destQuery
        val newDestQuery = curOrig?.name ?: st.originInputQuery
        _uiState.update {
            it.copy(
                selectedOriginStop = curDest?.takeIf { s -> s.stopId.isNotBlank() && !s.stopId.startsWith("q_") },
                originInputQuery = newOrigQuery,
                selectedDestStop = curOrig,
                destQuery = newDestQuery,
                reachableDestStops = emptyList(),
                originSearchResults = emptyList(),
                destSearchResults = emptyList(),
                activeSetupField = null,
                activeDestIndex = 0,
                errorMessage = null,
            )
        }
        curDest?.stopId?.takeIf { it.isNotBlank() && !it.startsWith("q_") }?.let {
            fetchReachableDestinationsFor(it)
        }
    }

    private fun fetchNearbyStopsAround(
        lat: Double,
        lon: Double,
        updateOriginGpsList: Boolean,
        autoSelectOrigin: Boolean = false,
    ) {
        viewModelScope.launch {
            try {
                val nearby = api.nearbyStops(
                    baseUrl = _uiState.value.serverUrl,
                    lat = lat,
                    lon = lon,
                    radiusM = 6000.0,
                    limit = 50,
                )
                val originCandidates = nearby.stops.take(12)
                _uiState.update { state ->
                    val newOrigin = if (autoSelectOrigin) {
                        originCandidates.firstOrNull() ?: state.selectedOriginStop
                    } else {
                        state.selectedOriginStop
                    }
                    state.copy(
                        isFetchingGps = false,
                        isServerUnavailable = false,
                        originGpsStops = if (updateOriginGpsList) originCandidates else state.originGpsStops,
                        nearbyDestStops = nearby.stops,
                        selectedOriginStop = newOrigin,
                        originInputQuery = if (autoSelectOrigin && newOrigin != null) newOrigin.name else state.originInputQuery,
                    )
                }
                if (autoSelectOrigin) {
                    _uiState.value.selectedOriginStop?.let { fetchReachableDestinationsFor(it.stopId) }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isFetchingGps = false,
                        isServerUnavailable = if (isConnectivityFailure(e)) true else it.isServerUnavailable,
                        errorMessage = if (isConnectivityFailure(e)) null else lCtx().getString(R.string.err_no_gps_stops),
                    )
                }
            }
        }
    }

    fun onOriginQueryChanged(query: String) {
        val trimmed = query.trim()
        _uiState.update {
            it.copy(
                originInputQuery = query,
                isOriginGpsResultsVisible = false,
                activeSetupField = if (trimmed.isNotEmpty()) SetupField.START else it.activeSetupField,
                selectedOriginStop = if (query.isBlank()) null else it.selectedOriginStop,
                selectedOriginPlace = if (query.isBlank() || it.selectedOriginPlace?.label != query) null else it.selectedOriginPlace,
                isOriginSearching = trimmed.isNotEmpty(),
                errorMessage = if (trimmed.isEmpty()) null else it.errorMessage,
            )
        }
        originSearchJob?.cancel()
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
                    originSearchResults = emptyList(),
                    originPlaceResults = emptyList(),
                    isOriginSearching = false,
                )
            }
            return
        }
        originSearchJob = viewModelScope.launch {
            delay(250)
            try {
                val placeResp = runCatching {
                    api.searchPlaces(_uiState.value.serverUrl, trimmed, mode = "bus", limit = 15)
                }.getOrNull()
                if (placeResp != null) {
                    val stopFallbacks = placeResp.results
                        .filter { it.kind == "bus_stop" }
                        .map {
                            StopDto(
                                stopId = it.stopId,
                                name = it.name,
                                lat = it.lat,
                                lon = it.lon,
                                towardsLabel = it.towardsLabel,
                                roadDir = it.roadDir,
                            )
                        }
                    _uiState.update {
                        it.copy(
                            originPlaceResults = placeResp.results,
                            originSearchResults = stopFallbacks,
                            isOriginSearching = false,
                            isServerUnavailable = false,
                            errorMessage = null,
                        )
                    }
                    return@launch
                }
                val resp = api.searchStops(_uiState.value.serverUrl, trimmed, limit = 20)
                _uiState.update {
                    it.copy(
                        originSearchResults = resp.stops,
                        originPlaceResults = emptyList(),
                        isOriginSearching = false,
                        isServerUnavailable = false,
                        errorMessage = null,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isOriginSearching = false,
                        isServerUnavailable = if (isConnectivityFailure(e)) true else it.isServerUnavailable,
                        errorMessage = if (isConnectivityFailure(e)) null else lCtx().getString(R.string.err_unable_reach_server),
                    )
                }
            }
        }
    }

    fun selectOriginStop(stop: StopDto, advanceToDestination: Boolean = false) {
        _uiState.update { state ->
            val originChanged = state.corridors?.origin?.stopId != stop.stopId
            state.copy(
                selectedOriginStop = stop,
                selectedOriginPlace = null,
                originInputQuery = stop.name,
                originSearchResults = emptyList(),
                originPlaceResults = emptyList(),
                viaStopId = null,
                isOriginGpsResultsVisible = false,
                isOriginSearching = false,
                reachableDestStops = emptyList(),
                corridors = if (originChanged) null else state.corridors,
                activeSetupField = if (advanceToDestination) SetupField.DESTINATION else null,
                activeDestIndex = 0,
                errorMessage = null,
            )
        }
        fetchReachableDestinationsFor(stop.stopId)
        if (stop.lat != 0.0 && stop.lon != 0.0) {
            fetchNearbyStopsAround(stop.lat, stop.lon, updateOriginGpsList = false)
        }
    }

    fun selectOriginPlace(place: SelectedPlace) {
        _uiState.update { state ->
            state.copy(
                selectedOriginStop = null,
                selectedOriginPlace = place,
                originInputQuery = place.label,
                originSearchResults = emptyList(),
                originPlaceResults = emptyList(),
                viaStopId = null,
                isOriginGpsResultsVisible = false,
                isOriginSearching = false,
                reachableDestStops = emptyList(),
                corridors = null,
                activeSetupField = null,
                activeDestIndex = 0,
                errorMessage = null,
            )
        }
        if (place.lat != 0.0 && place.lon != 0.0) {
            fetchNearbyStopsAround(place.lat, place.lon, updateOriginGpsList = false)
        }
    }

    fun selectOriginPlaceItem(item: PlaceSearchItemDto) {
        if (item.kind == "bus_stop" && item.stopId.isNotBlank()) {
            selectOriginStop(
                StopDto(
                    stopId = item.stopId,
                    stopCode = item.stopCode,
                    name = item.name,
                    lat = item.lat,
                    lon = item.lon,
                    towardsLabel = item.towardsLabel,
                    roadDir = item.roadDir,
                )
            )
        } else {
            selectOriginPlace(
                SelectedPlace(
                    label = item.name,
                    subtitle = item.subtitle,
                    lat = item.lat,
                    lon = item.lon,
                    kind = item.kind,
                )
            )
        }
    }

    fun addExtraDestination() {
        _uiState.update { state ->
            if (state.extraDestinations.size >= 4) return@update state
            state.copy(
                extraDestinations = state.extraDestinations + DestinationInput(),
                errorMessage = null,
            )
        }
    }

    fun removeExtraDestination(extraIndex: Int) {
        destSearchJob?.cancel()
        _uiState.update { state ->
            if (extraIndex !in state.extraDestinations.indices) return@update state
            val updated = state.extraDestinations.toMutableList().apply { removeAt(extraIndex) }
            val removedDestIdx = extraIndex + 1
            val nextField = if (state.activeSetupField == SetupField.DESTINATION && state.activeDestIndex == removedDestIdx) {
                null
            } else {
                state.activeSetupField
            }
            val nextDestIndex = when {
                state.activeDestIndex == removedDestIdx -> 0
                state.activeDestIndex > removedDestIdx -> state.activeDestIndex - 1
                else -> state.activeDestIndex
            }
            state.copy(
                extraDestinations = updated,
                activeSetupField = nextField,
                activeDestIndex = nextDestIndex,
                destSearchResults = if (nextField == null) emptyList() else state.destSearchResults,
                isDestSearching = false,
                errorMessage = null,
            )
        }
    }

    private fun fetchReachableDestinationsFor(originStopId: String) {
        if (originStopId.isBlank() || originStopId.startsWith("q_")) return
        reachableDestJob?.cancel()
        _uiState.update { it.copy(isLoadingReachableDests = true) }
        reachableDestJob = viewModelScope.launch {
            try {
                val resp = api.reachableStops(
                    baseUrl = _uiState.value.serverUrl,
                    originStopId = originStopId,
                    limit = 80,
                )
                if (_uiState.value.selectedOriginStop?.stopId == originStopId) {
                    _uiState.update {
                        it.copy(
                            reachableDestStops = resp.stops,
                            isLoadingReachableDests = false,
                        )
                    }
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingReachableDests = false) }
            }
        }
    }

    fun goToDestinationStep() {
        val st = _uiState.value
        if (st.selectedOriginStop == null && st.gpsFix == null) {
            _uiState.update { it.copy(errorMessage = lCtx().getString(R.string.err_select_origin_dest)) }
            return
        }
        val orig = st.selectedOriginStop
        if (orig != null) {
            if (orig.lat != 0.0 && orig.lon != 0.0 && st.nearbyDestStops.isEmpty()) {
                fetchNearbyStopsAround(orig.lat, orig.lon, updateOriginGpsList = false)
            }
            if (st.reachableDestStops.isEmpty() && !st.isLoadingReachableDests) {
                fetchReachableDestinationsFor(orig.stopId)
            }
        }
        _uiState.update {
            it.copy(
                step = AppStep.ROUTE_SETUP,
                activeSetupField = SetupField.DESTINATION,
                destQuery = "",
                selectedDestStop = null,
                destSearchResults = emptyList(),
                isDestTypingActive = false,
                isDestSearching = false,
                errorMessage = null,
            )
        }
    }

    fun backToOriginStep() {
        pollingJob?.cancel()
        _uiState.update {
            it.copy(
                step = AppStep.ROUTE_SETUP,
                activeSetupField = null,
                originSearchResults = emptyList(),
                destSearchResults = emptyList(),
                isOriginGpsResultsVisible = false,
                isOriginSearching = false,
                selectedBus = null,
                busDetails = null,
                errorMessage = null,
            )
        }
    }

    fun onDestQueryChanged(query: String, destIndex: Int = _uiState.value.activeDestIndex) {
        val trimmed = query.trim()
        _uiState.update { state ->
            val updatedExtra = if (destIndex > 0 && (destIndex - 1) in state.extraDestinations.indices) {
                state.extraDestinations.toMutableList().also { list ->
                    list[destIndex - 1] = DestinationInput(query = query, selectedStop = null)
                }
            } else {
                state.extraDestinations
            }
            state.copy(
                destQuery = if (destIndex == 0) query else state.destQuery,
                selectedDestStop = if (destIndex == 0) null else state.selectedDestStop,
                selectedDestPlace = if (destIndex == 0 && (query.isBlank() || state.selectedDestPlace?.label != query)) null else state.selectedDestPlace,
                extraDestinations = updatedExtra,
                activeDestIndex = destIndex,
                activeSetupField = if (trimmed.isNotEmpty()) SetupField.DESTINATION else state.activeSetupField,
                isDestTypingActive = query.isNotBlank(),
                isDestSearching = trimmed.isNotEmpty(),
                errorMessage = if (trimmed.isEmpty()) null else state.errorMessage,
            )
        }
        destSearchJob?.cancel()
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
                    destSearchResults = emptyList(),
                    destPlaceResults = emptyList(),
                    isDestTypingActive = false,
                    isDestSearching = false,
                )
            }
            return
        }
        destSearchJob = viewModelScope.launch {
            delay(250)
            try {
                val placeResp = runCatching {
                    api.searchPlaces(_uiState.value.serverUrl, trimmed, mode = "bus", limit = 20)
                }.getOrNull()
                if (placeResp != null) {
                    val stopFallbacks = placeResp.results
                        .filter { it.kind == "bus_stop" }
                        .map {
                            StopDto(
                                stopId = it.stopId,
                                name = it.name,
                                lat = it.lat,
                                lon = it.lon,
                                towardsLabel = it.towardsLabel,
                                roadDir = it.roadDir,
                            )
                        }
                    _uiState.update {
                        it.copy(
                            destPlaceResults = placeResp.results,
                            destSearchResults = stopFallbacks,
                            isDestSearching = false,
                            isServerUnavailable = false,
                            errorMessage = null,
                        )
                    }
                    return@launch
                }
                val originId = _uiState.value.selectedOriginStop?.stopId
                    ?.takeIf { it.isNotBlank() && !it.startsWith("q_") }
                val resp = api.searchStops(
                    baseUrl = _uiState.value.serverUrl,
                    query = trimmed,
                    limit = 25,
                    originStopId = originId,
                )
                _uiState.update {
                    it.copy(
                        destSearchResults = resp.stops,
                        destPlaceResults = emptyList(),
                        isDestSearching = false,
                        isServerUnavailable = false,
                        errorMessage = null,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isDestSearching = false,
                        isServerUnavailable = if (isConnectivityFailure(e)) true else it.isServerUnavailable,
                        errorMessage = if (isConnectivityFailure(e)) null else lCtx().getString(R.string.err_unable_reach_server),
                    )
                }
            }
        }
    }

    fun selectDestStop(stop: StopDto, destIndex: Int = _uiState.value.activeDestIndex) {
        _uiState.update { state ->
            val updatedExtra = if (destIndex > 0 && (destIndex - 1) in state.extraDestinations.indices) {
                state.extraDestinations.toMutableList().also { list ->
                    list[destIndex - 1] = DestinationInput(query = stop.name, selectedStop = stop)
                }
            } else {
                state.extraDestinations
            }
            state.copy(
                selectedDestStop = if (destIndex == 0) stop else state.selectedDestStop,
                selectedDestPlace = if (destIndex == 0) null else state.selectedDestPlace,
                destQuery = if (destIndex == 0) stop.name else state.destQuery,
                extraDestinations = updatedExtra,
                destSearchResults = emptyList(),
                destPlaceResults = emptyList(),
                viaStopId = null,
                activeSetupField = null,
                activeDestIndex = 0,
                isDestTypingActive = false,
                isDestSearching = false,
                errorMessage = null,
            )
        }
    }

    fun selectDestPlace(place: SelectedPlace, destIndex: Int = _uiState.value.activeDestIndex) {
        _uiState.update { state ->
            val placeholderStop = StopDto(
                stopId = "q_${place.label.lowercase()}",
                name = place.label,
                lat = place.lat,
                lon = place.lon,
            )
            val updatedExtra = if (destIndex > 0 && (destIndex - 1) in state.extraDestinations.indices) {
                state.extraDestinations.toMutableList().also { list ->
                    list[destIndex - 1] = DestinationInput(query = place.label, selectedStop = placeholderStop)
                }
            } else {
                state.extraDestinations
            }
            state.copy(
                selectedDestStop = if (destIndex == 0) null else state.selectedDestStop,
                selectedDestPlace = if (destIndex == 0) place else state.selectedDestPlace,
                destQuery = if (destIndex == 0) place.label else state.destQuery,
                extraDestinations = updatedExtra,
                destSearchResults = emptyList(),
                destPlaceResults = emptyList(),
                viaStopId = null,
                activeSetupField = null,
                activeDestIndex = 0,
                isDestTypingActive = false,
                isDestSearching = false,
                errorMessage = null,
            )
        }
    }

    fun selectDestPlaceItem(item: PlaceSearchItemDto, destIndex: Int = _uiState.value.activeDestIndex) {
        if (item.kind == "bus_stop" && item.stopId.isNotBlank()) {
            selectDestStop(
                StopDto(
                    stopId = item.stopId,
                    stopCode = item.stopCode,
                    name = item.name,
                    lat = item.lat,
                    lon = item.lon,
                    towardsLabel = item.towardsLabel,
                    roadDir = item.roadDir,
                ),
                destIndex = destIndex,
            )
        } else {
            selectDestPlace(
                SelectedPlace(
                    label = item.name,
                    subtitle = item.subtitle,
                    lat = item.lat,
                    lon = item.lon,
                    kind = item.kind,
                ),
                destIndex = destIndex,
            )
        }
    }

    fun selectInterchangeVia(stop: StopDto) {
        _uiState.update { it.copy(viaStopId = stop.stopId, corridors = null, isLoading = true) }
        restartPolling()
    }

    fun launchTripPair(pair: SavedTripPair) {
        val hasValidOriginId = pair.origin.stopId.isNotBlank() && !pair.origin.stopId.startsWith("q_")
        val originPlace = if (!hasValidOriginId && pair.originLat != null && pair.originLon != null) {
            SelectedPlace(label = pair.origin.name, lat = pair.originLat, lon = pair.originLon, kind = pair.originKind ?: "place")
        } else {
            null
        }
        val destPlace = if (pair.destLat != null && pair.destLon != null && pair.dest.stopId.startsWith("q_")) {
            SelectedPlace(label = pair.dest.name, lat = pair.destLat, lon = pair.destLon, kind = pair.destKind ?: "place")
        } else {
            null
        }
        _uiState.update {
            it.copy(
                selectedOriginStop = if (hasValidOriginId) pair.origin else null,
                selectedOriginPlace = originPlace,
                originInputQuery = pair.origin.name,
                selectedDestStop = if (destPlace == null) pair.dest else null,
                selectedDestPlace = destPlace,
                destQuery = pair.dest.name,
                viaStopId = null,
                extraDestinations = pair.extraDests.map { extra ->
                    DestinationInput(query = extra.name, selectedStop = extra)
                },
                originSearchResults = emptyList(),
                originPlaceResults = emptyList(),
                destSearchResults = emptyList(),
                destPlaceResults = emptyList(),
                activeDestIndex = 0,
                isDestTypingActive = false,
            )
        }
        if (pair.origin.lat != 0.0 && pair.origin.lon != 0.0) {
            fetchNearbyStopsAround(pair.origin.lat, pair.origin.lon, updateOriginGpsList = false)
        }
        openMainScreen()
    }

    fun togglePinTrip(pair: SavedTripPair) {
        val idx = tripPairs.indexOfFirst {
            it.origin.name.equals(pair.origin.name, ignoreCase = true) &&
                it.dest.name.equals(pair.dest.name, ignoreCase = true) &&
                it.extraDests.map { d -> d.name.lowercase() } == pair.extraDests.map { d -> d.name.lowercase() }
        }
        if (idx >= 0) {
            tripPairs[idx] = tripPairs[idx].copy(pinned = !tripPairs[idx].pinned)
            saveList(KEY_TRIP_PAIRS, tripPairs)
            _uiState.update { it.copy(quickTrips = sortedTripPairs()) }
        }
    }

    private fun collectActiveDestinations(state: CorridorUiState): List<DestinationInput> {
        val all = buildList {
            if (state.destQuery.isNotBlank()) {
                add(DestinationInput(query = state.destQuery.trim(), selectedStop = state.selectedDestStop))
            }
            state.extraDestinations.forEach { extra ->
                if (extra.query.isNotBlank()) {
                    add(DestinationInput(query = extra.query.trim(), selectedStop = extra.selectedStop))
                }
            }
        }
        val seen = HashSet<String>()
        return all.filter { seen.add(it.query.lowercase()) }
    }

    fun openMainScreen() {
        val state = _uiState.value
        val activeDests = collectActiveDestinations(state)
        if (activeDests.isEmpty()) {
            _uiState.update { it.copy(errorMessage = lCtx().getString(R.string.err_select_origin_dest)) }
            return
        }
        if (state.selectedOriginStop == null && state.selectedOriginPlace == null && state.gpsFix == null) {
            _uiState.update { it.copy(errorMessage = lCtx().getString(R.string.err_select_origin_dest)) }
            return
        }

        state.selectedOriginStop?.let { recordFrequentOrigin(it) }
        val destStopsToRecord = activeDests.mapIndexed { idx, entry ->
            entry.selectedStop ?: StopDto(
                stopId = "q_${entry.query.lowercase()}",
                name = entry.query,
                lat = if (idx == 0) (state.selectedDestPlace?.lat ?: 0.0) else 0.0,
                lon = if (idx == 0) (state.selectedDestPlace?.lon ?: 0.0) else 0.0,
            )
        }
        destStopsToRecord.forEach { recordFrequentDest(it) }

        val originForPair = state.selectedOriginStop ?: StopDto(
            stopId = "q_${state.originInputQuery.trim().ifBlank { "gps" }.lowercase()}",
            name = state.selectedOriginPlace?.label ?: state.originInputQuery.trim().ifBlank { lCtx().getString(R.string.label_gps_stand) },
            lat = state.selectedOriginPlace?.lat ?: state.gpsFix?.lat ?: 0.0,
            lon = state.selectedOriginPlace?.lon ?: state.gpsFix?.lon ?: 0.0,
        )
        recordTripPair(
            origin = originForPair,
            dest = destStopsToRecord.first(),
            extraDests = destStopsToRecord.drop(1),
            originPlace = state.selectedOriginPlace,
            destPlace = state.selectedDestPlace,
        )

        _uiState.update {
            it.copy(
                step = AppStep.MAIN_TRACK,
                activeTrackViewMode = it.defaultTrackViewMode,
                activeSetupField = null,
                activeDestIndex = 0,
                corridors = null,
                corridorDestinationLabels = emptyMap(),
                routeIdToDestinations = emptyMap(),
                errorMessage = null,
                isServerUnavailable = false,
                isReconnecting = false,
                isDestTypingActive = false,
                frequentOriginOptions = freqOrigins.take(3).map { e -> e.stop },
                frequentDestOptions = freqDests.take(3).map { e -> e.stop },
                quickTrips = sortedTripPairs(),
                reverseLastTrip = computeReverseTrip(),
            )
        }
        TelemetryManager.trackEvent(
            "corridor_search",
            mapOf(
                "origin_name" to originForPair.name,
                "dest_name" to destStopsToRecord.first().name,
                "dest_count" to destStopsToRecord.size.toString(),
                "view_mode" to _uiState.value.activeTrackViewMode.name,
            ),
        )
        restartPolling()
    }

    fun backToDestinationStep() {
        backToOriginStep()
    }

    fun updateThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _uiState.update { it.copy(themeMode = mode) }
        TelemetryManager.updateProfileState(themeMode = mode.name)
        TelemetryManager.trackEvent("theme_changed", mapOf("theme" to mode.name))
    }

    fun updateAppLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_APP_LANGUAGE, language.name).apply()
        _uiState.update { it.copy(appLanguage = language) }
        TelemetryManager.updateProfileState(language = language.name)
        TelemetryManager.trackEvent("language_changed", mapOf("language" to language.name))
    }

    fun updateJourneyAlertMode(mode: JourneyAlertMode) {
        prefs.edit().putInt(KEY_JOURNEY_ALERT_MODE, mode.level).apply()
        _uiState.update { it.copy(journeyAlertMode = mode) }
    }

    fun setDestPreAlertEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEST_PRE_ALERT_ENABLED, enabled).apply()
        _uiState.update { it.copy(destPreAlertEnabled = enabled) }
        JourneySessionBridge.updateSession { it.copy(destPreAlertEnabled = enabled) }
    }

    fun toggleCustomJourneyStopAlert(stopIndex: Int) {
        TelemetryManager.trackEvent("custom_stop_alert_toggled", mapOf("stop_index" to stopIndex.toString()))
        JourneySessionBridge.updateSession { session ->
            val next = if (stopIndex in session.customAlertStopIndices) {
                session.customAlertStopIndices - stopIndex
            } else {
                session.customAlertStopIndices + stopIndex
            }
            session.copy(customAlertStopIndices = next)
        }
    }

    fun updateUseExpectedBusLocation(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_EXPECTED_BUS_LOCATION, enabled).apply()
        _uiState.update { it.copy(useExpectedBusLocation = enabled) }
    }

    fun updateDefaultTrackViewMode(mode: LiveTrackViewMode) {
        prefs.edit().putString(KEY_DEFAULT_TRACK_VIEW_MODE, mode.name).apply()
        _uiState.update {
            it.copy(
                defaultTrackViewMode = mode,
                activeTrackViewMode = mode,
            )
        }
        TelemetryManager.updateProfileState(viewMode = mode.name)
        TelemetryManager.trackEvent("view_mode_changed", mapOf("view_mode" to mode.name, "default" to "true"))
    }

    fun updateFloatingBubbleEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FLOATING_BUBBLE_ENABLED, enabled).apply()
        _uiState.update { it.copy(floatingBubbleEnabled = enabled) }
    }

    fun updateAutoStartBubbleOnJourney(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_START_BUBBLE, enabled).apply()
        _uiState.update { it.copy(autoStartBubbleOnJourney = enabled) }
    }

    fun updateMetroMicListenerEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_METRO_MIC_LISTENER, enabled).apply()
        _uiState.update { it.copy(metroMicListenerEnabled = enabled) }
        val active = JourneySessionBridge.activeSession.value
        if (active?.transitMode == TransitMode.METRO) {
            val ctx = getApplication<Application>()
            val intent = Intent(ctx, JourneyTrackingService::class.java).apply {
                action = JourneyTrackingService.ACTION_TOGGLE_METRO_MIC
            }
            runCatching { ctx.startService(intent) }
        }
    }

    fun updateDefaultMetroViewMode(mode: MetroJourneyViewMode) {
        prefs.edit().putString(KEY_DEFAULT_METRO_VIEW_MODE, mode.name).apply()
        _uiState.update { it.copy(defaultMetroViewMode = mode) }
    }

    fun updateDefaultDelhiMap3dNav(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEFAULT_DELHI_MAP_3D, enabled).apply()
        _uiState.update { it.copy(defaultDelhiMap3dNav = enabled) }
    }

    fun updatePreArrivalAlertLeadSec(seconds: Int) {
        val clamped = seconds.coerceIn(15, 90)
        prefs.edit().putInt(KEY_PRE_ARRIVAL_ALERT_LEAD_SEC, clamped).apply()
        _uiState.update { it.copy(preArrivalAlertLeadSec = clamped) }
    }

    fun setActiveTrackViewMode(mode: LiveTrackViewMode) {
        _uiState.update { it.copy(activeTrackViewMode = mode) }
        if (mode == LiveTrackViewMode.MAP) {
            loadMetroNetworkIfNeeded()
        }
        TelemetryManager.updateProfileState(viewMode = mode.name)
        TelemetryManager.trackEvent("view_mode_changed", mapOf("view_mode" to mode.name))
    }

    fun toggleMetroOverlayOnMap() {
        val next = !_uiState.value.showMetroOverlayOnMap
        _uiState.update { it.copy(showMetroOverlayOnMap = next) }
        if (next) {
            loadMetroNetworkIfNeeded()
        }
    }

    private fun loadMetroNetworkIfNeeded() {
        if (_uiState.value.metroNetwork != null || metroNetworkJob?.isActive == true) return
        val serverUrl = _uiState.value.serverUrl
        metroNetworkJob = viewModelScope.launch {
            runCatching { api.getMetroNetwork(serverUrl) }
                .onSuccess { net ->
                    if (net.stations.isNotEmpty() || net.lines.isNotEmpty()) {
                        _uiState.update { it.copy(metroNetwork = net) }
                    }
                }
        }
    }

    fun setShowSettingsScreen(show: Boolean) {
        _uiState.update {
            it.copy(
                showSettingsScreen = show,
                showAboutScreen = if (!show) false else it.showAboutScreen,
            )
        }
    }

    fun setShowAboutScreen(show: Boolean) {
        _uiState.update { it.copy(showAboutScreen = show) }
    }

    fun switchRoadSide(alternate: StopDto) {
        _uiState.update {
            it.copy(
                selectedOriginStop = alternate,
                originInputQuery = alternate.name,
                reachableDestStops = emptyList(),
            )
        }
        fetchReachableDestinationsFor(alternate.stopId)
        restartPolling()
    }

    fun toggleBusAlarm(bus: ApproachingBusDto, leadStops: Int = 1) {
        val state = _uiState.value
        val current = state.watchedAlarm
        if (current != null && current.vehicleId == bus.vehicleId) {
            clearWatchedAlarm()
            return
        }
        val clampedLead = leadStops.coerceIn(1, 3)
        val origin = state.corridors?.origin ?: state.selectedOriginStop
        val targetName = origin?.name ?: lCtx().getString(R.string.default_your_bus_stop)
        val alarm = WatchedBusAlarm(
            vehicleId = bus.vehicleId,
            routeId = bus.routeId,
            routeNumber = bus.routeNumber,
            targetStopName = targetName,
            leadStops = clampedLead,
            triggered = false,
        )
        val ctx = getApplication<Application>()
        BusAlarmNotifier.ensureChannel(ctx)

        val loadedDetails = state.busDetails?.takeIf {
            it.routeId == bus.routeId && it.vehicle?.vehicleId == bus.vehicleId
        }
        val eval = if (loadedDetails != null) {
            evaluateBusDetailsForAlarm(loadedDetails, state.useExpectedBusLocation, clampedLead)
        } else {
            evaluateCorridorBusForAlarm(bus, state.useExpectedBusLocation, clampedLead)
        }

        BusWatchBridge.startWatching(
            alarm = alarm,
            originStopId = origin?.stopId,
            serverUrl = state.serverUrl,
            useExpectedLocation = state.useExpectedBusLocation,
        )
        TelemetryManager.trackEvent(
            "bus_arrival_alert_toggled",
            mapOf("enabled" to "true", "route" to bus.routeNumber),
        )

        if (eval.shouldTrigger) {
            fireAlarmIfNeeded(alarm, bus)
        } else {
            runCatching {
                ContextCompat.startForegroundService(ctx, Intent(ctx, BusArrivalWatchService::class.java))
            }
        }
    }

    fun clearWatchedAlarm() {
        val hadWatch = BusWatchBridge.config.value != null
        BusWatchBridge.clear()
        _uiState.update { it.copy(watchedAlarm = null) }
        if (hadWatch) {
            val ctx = getApplication<Application>()
            runCatching {
                ctx.startService(
                    Intent(ctx, BusArrivalWatchService::class.java).apply {
                        action = BusArrivalWatchService.ACTION_STOP_WATCH
                    }
                )
            }
        }
    }

    fun onBusClicked(bus: ApproachingBusDto) {
        detailsJob?.cancel()
        val state = _uiState.value
        _uiState.update {
            it.copy(
                selectedBus = bus,
                busDetails = null,
                isLoadingBusDetails = true,
                busDetailsError = null,
            )
        }
        detailsJob = viewModelScope.launch {
            try {
                val originId = state.corridors?.origin?.stopId ?: state.selectedOriginStop?.stopId
                val matchingDestQuery = state.routeIdToDestinations[bus.routeId]
                    ?.firstOrNull()?.query
                    ?: collectActiveDestinations(state).firstOrNull()?.query
                val details = api.getBusDetails(
                    baseUrl = state.serverUrl,
                    routeId = bus.routeId,
                    vehicleId = bus.vehicleId,
                    originStopId = originId,
                    destQuery = matchingDestQuery?.ifBlank { null },
                )
                _uiState.update {
                    it.copy(
                        busDetails = details,
                        isLoadingBusDetails = false,
                        busDetailsError = details.error,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingBusDetails = false,
                        busDetailsError = lCtx().getString(R.string.err_could_not_load_bus_details),
                    )
                }
            }
        }
    }

    fun onDismissBusDetails() {
        detailsJob?.cancel()
        _uiState.update {
            it.copy(
                selectedBus = null,
                busDetails = null,
                isLoadingBusDetails = false,
                busDetailsError = null,
            )
        }
    }

    fun refreshNow() {
        if (_uiState.value.step == AppStep.MAIN_TRACK && collectActiveDestinations(_uiState.value).isNotEmpty()) {
            restartPolling()
        }
    }

    private fun recordFrequentOrigin(stop: StopDto) {
        freqOrigins = upsertFrequent(freqOrigins, stop)
        saveList(KEY_FREQ_ORIGINS, freqOrigins)
    }

    private fun recordFrequentDest(stop: StopDto) {
        freqDests = upsertFrequent(freqDests, stop)
        saveList(KEY_FREQ_DESTS, freqDests)
    }

    private fun recordTripPair(
        origin: StopDto,
        dest: StopDto,
        extraDests: List<StopDto> = emptyList(),
        originPlace: SelectedPlace? = null,
        destPlace: SelectedPlace? = null,
    ) {
        val now = System.currentTimeMillis()
        val extraNames = extraDests.map { it.name.lowercase() }
        val idx = tripPairs.indexOfFirst {
            it.origin.name.equals(origin.name, ignoreCase = true) &&
                it.dest.name.equals(dest.name, ignoreCase = true) &&
                it.extraDests.map { d -> d.name.lowercase() } == extraNames
        }
        if (idx >= 0) {
            val prev = tripPairs[idx]
            tripPairs[idx] = prev.copy(
                origin = origin,
                dest = dest,
                extraDests = extraDests,
                viaStop = null,
                count = prev.count + 1,
                lastUsedMs = now,
                originLat = originPlace?.lat ?: prev.originLat,
                originLon = originPlace?.lon ?: prev.originLon,
                originKind = originPlace?.kind ?: prev.originKind,
                destLat = destPlace?.lat ?: prev.destLat,
                destLon = destPlace?.lon ?: prev.destLon,
                destKind = destPlace?.kind ?: prev.destKind,
            )
        } else {
            tripPairs.add(
                SavedTripPair(
                    origin = origin,
                    dest = dest,
                    extraDests = extraDests,
                    count = 1,
                    lastUsedMs = now,
                    originLat = originPlace?.lat,
                    originLon = originPlace?.lon,
                    originKind = originPlace?.kind,
                    destLat = destPlace?.lat,
                    destLon = destPlace?.lon,
                    destKind = destPlace?.kind,
                )
            )
        }
        tripPairs = tripPairs
            .sortedWith(
                compareByDescending<SavedTripPair> { it.pinned }
                    .thenByDescending { it.lastUsedMs }
            )
            .take(12)
            .toMutableList()
        saveList(KEY_TRIP_PAIRS, tripPairs)
    }

    private fun upsertFrequent(
        list: MutableList<FrequentStopEntry>,
        stop: StopDto,
    ): MutableList<FrequentStopEntry> {
        val now = System.currentTimeMillis()
        val idx = list.indexOfFirst {
            it.stop.stopId == stop.stopId || it.stop.name.equals(stop.name, ignoreCase = true)
        }
        if (idx >= 0) {
            val prev = list[idx]
            list[idx] = FrequentStopEntry(stop = stop, count = prev.count + 1, lastUsedMs = now)
        } else {
            list.add(FrequentStopEntry(stop = stop, count = 1, lastUsedMs = now))
        }
        return list
            .sortedWith(compareByDescending<FrequentStopEntry> { it.count }.thenByDescending { it.lastUsedMs })
            .take(10)
            .toMutableList()
    }

    private inline fun <reified T> loadList(key: String): MutableList<T> {
        val raw = prefs.getString(key, null) ?: return mutableListOf()
        return try {
            json.decodeFromString<List<T>>(raw).toMutableList()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private inline fun <reified T> saveList(key: String, list: List<T>) {
        try {
            prefs.edit().putString(key, json.encodeToString(list)).apply()
        } catch (_: Exception) {
        }
    }

    private fun restartPolling() {
        if (_uiState.value.activeTrackViewMode == LiveTrackViewMode.MAP && _uiState.value.showMetroOverlayOnMap) {
            loadMetroNetworkIfNeeded()
        }
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (isActive) {
                fetchCorridorsOnce()
                delay(api.adaptivePollIntervalMs)
            }
        }
    }

    private suspend fun fetchCorridorsOnce() {
        val state = _uiState.value
        val activeDests = collectActiveDestinations(state)
        if (activeDests.isEmpty()) return

        val originId = state.selectedOriginStop?.stopId
        val originLat = state.selectedOriginPlace?.lat ?: state.gpsFix?.lat
        val originLon = state.selectedOriginPlace?.lon ?: state.gpsFix?.lon
        if (originId == null && (originLat == null || originLon == null)) return

        _uiState.update { it.copy(isLoading = state.corridors == null) }
        try {
            val fetchedResults = coroutineScope {
                activeDests.mapIndexed { idx, target ->
                    async {
                        val dLat = if (idx == 0) state.selectedDestPlace?.lat else target.selectedStop?.lat?.takeIf { it != 0.0 }
                        val dLon = if (idx == 0) state.selectedDestPlace?.lon else target.selectedStop?.lon?.takeIf { it != 0.0 }
                        runCatching {
                            target to api.getCorridors(
                                baseUrl = state.serverUrl,
                                destQuery = target.query,
                                originStopId = originId,
                                lat = originLat,
                                lon = originLon,
                                maxKm = state.maxKm,
                                viaStopId = state.viaStopId,
                                destLat = dLat,
                                destLon = dLon,
                            )
                        }
                    }
                }.awaitAll()
            }
            val successes = fetchedResults.mapNotNull { it.getOrNull() }
            if (successes.isEmpty()) {
                val firstFailure = fetchedResults.firstNotNullOfOrNull { it.exceptionOrNull() }
                    ?: IllegalStateException(lCtx().getString(R.string.err_failed_load_corridors))
                throw firstFailure
            }
            val merged = mergeCorridorResponses(successes, state.maxKm)
            val resp = merged.response
            // Also update selectedOriginStop if server picked a real stop_id from reverse/GPS
            val resolvedOrigin = resp.origin
            _uiState.update {
                it.copy(
                    corridors = resp,
                    corridorDestinationLabels = merged.corridorDestinations,
                    routeIdToDestinations = merged.routeIdToDestinations,
                    selectedOriginStop = resolvedOrigin ?: it.selectedOriginStop,
                    isLoading = false,
                    isReconnecting = false,
                    isServerUnavailable = false,
                    errorMessage = resp.error,
                    lastUpdatedLabel = timeFormat.format(Date()),
                    lastPollWallMs = System.currentTimeMillis(),
                )
            }
            checkWatchedBusAlarm(resp)
        } catch (e: Exception) {
            val connErr = isConnectivityFailure(e)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isReconnecting = it.corridors != null,
                    isServerUnavailable = it.corridors == null && connErr,
                    errorMessage = when {
                        it.corridors != null -> lCtx().getString(R.string.err_reconnecting)
                        connErr -> null
                        else -> lCtx().getString(R.string.err_unable_reach_server)
                    },
                )
            }
        }
    }

    private fun checkWatchedBusAlarm(resp: CorridorsResponse) {
        val alarm = _uiState.value.watchedAlarm ?: return
        if (alarm.triggered) return
        val match = resp.corridors
            .flatMap { it.approachingBuses }
            .firstOrNull { it.vehicleId == alarm.vehicleId } ?: return
        val eval = evaluateCorridorBusForAlarm(match, _uiState.value.useExpectedBusLocation, alarm.leadStops)
        if (eval.shouldTrigger) {
            fireAlarmIfNeeded(alarm, match)
        }
    }

    private fun fireAlarmIfNeeded(alarm: WatchedBusAlarm, bus: ApproachingBusDto) {
        val ctx = lCtx()
        val prefix = ctx.getString(R.string.watch_one_stop_away, alarm.targetStopName)
        val nearStop = bus.nearStop.ifBlank { alarm.targetStopName }
        val etaHint = ctx.getString(R.string.watch_eta_suffix, bus.etaMinutes)
        BusAlarmNotifier.triggerArrivalAlert(
            context = ctx,
            title = ctx.getString(R.string.watch_alert_title, bus.routeNumber, prefix),
            body = ctx.getString(R.string.watch_alert_body, bus.vehicleId, nearStop, etaHint),
        )
        BusWatchBridge.markTriggered(alarm.vehicleId)
        _uiState.update { it.copy(watchedAlarm = alarm.copy(triggered = true)) }
        val appCtx = getApplication<Application>()
        runCatching {
            appCtx.startService(
                Intent(appCtx, BusArrivalWatchService::class.java).apply {
                    action = BusArrivalWatchService.ACTION_STOP_WATCH
                }
            )
        }
    }

    fun startJourney(
        routeIds: List<String>,
        targetStop: StopDto? = null,
        returnStep: AppStep = AppStep.MAIN_TRACK,
    ) {
        clearWatchedAlarm()
        val state = _uiState.value
        val origin = if (returnStep == AppStep.JOURNEY_PLANNER) {
            state.selectedOriginStop
        } else {
            state.corridors?.origin ?: state.selectedOriginStop
        }
        val matchedTargets = if (targetStop != null) {
            listOf(DestinationInput(query = targetStop.name, selectedStop = targetStop))
        } else {
            val fromRoutes = routeIds
                .flatMap { rid -> state.routeIdToDestinations[rid].orEmpty() }
                .distinctBy { it.query.trim().lowercase() }
            fromRoutes.ifEmpty { collectActiveDestinations(state) }
        }
        if (origin == null || matchedTargets.isEmpty()) {
            _uiState.update { it.copy(errorMessage = lCtx().getString(R.string.err_select_before_journey)) }
            return
        }

        pollingJob?.cancel()
        nearbyBusesJob?.cancel()
        journeyLoadJob?.cancel()
        JourneySessionBridge.clearCompletedSummary()

        _uiState.update {
            it.copy(
                step = AppStep.JOURNEY_TRACK,
                journeyReturnStep = returnStep,
                isLoadingJourneyRoute = true,
                journeyError = null,
                journeyRouteOptions = emptyList(),
                selectedJourneyRouteId = null,
                journeySummary = null,
            )
        }

        journeyLoadJob = viewModelScope.launch {
            try {
                val responses = coroutineScope {
                    matchedTargets.map { target ->
                        async {
                            runCatching {
                                api.getJourneyRoute(
                                    baseUrl = state.serverUrl,
                                    originStopId = origin.stopId,
                                    destQuery = target.query,
                                    destStopId = target.selectedStop?.stopId?.takeIf { !it.startsWith("q_") },
                                    routeIds = routeIds,
                                )
                            }
                        }
                    }.awaitAll()
                }
                val successes = responses.mapNotNull { it.getOrNull() }
                if (successes.isEmpty()) {
                    val err = responses.firstNotNullOfOrNull { it.exceptionOrNull() }
                        ?: IllegalStateException(lCtx().getString(R.string.err_could_not_load_journey))
                    throw err
                }
                val routes = successes
                    .flatMap { it.routes }
                    .distinctBy { it.routeId }
                if (routes.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isLoadingJourneyRoute = false,
                            journeyError = successes.firstNotNullOfOrNull { r -> r.error }
                                ?: lCtx().getString(R.string.err_no_route_stops_journey),
                        )
                    }
                    return@launch
                }
                val chosen = routes.first()
                _uiState.update {
                    it.copy(
                        isLoadingJourneyRoute = false,
                        journeyRouteOptions = routes,
                        selectedJourneyRouteId = chosen.routeId,
                        journeyError = null,
                    )
                }
                val fallbackDest = matchedTargets.first().query
                launchJourneyService(chosen, origin.name, chosen.stops.lastOrNull()?.name ?: fallbackDest)
            } catch (e: Exception) {
                val httpDetail = extractHttpErrorDetail(e)
                _uiState.update {
                    it.copy(
                        isLoadingJourneyRoute = false,
                        isServerUnavailable = if (isConnectivityFailure(e)) true else it.isServerUnavailable,
                        journeyError = when {
                            isConnectivityFailure(e) -> null
                            !httpDetail.isNullOrBlank() -> httpDetail
                            e.message?.startsWith("HTTP 404") == true ->
                                lCtx().getString(R.string.err_no_route_stops_journey)
                            else -> lCtx().getString(R.string.err_could_not_load_journey)
                        },
                    )
                }
            }
        }
    }

    fun selectJourneyRouteOption(route: JourneyRouteOptionDto) {
        val state = _uiState.value
        val existing = JourneySessionBridge.activeSession.value
        val originName = route.stops.firstOrNull()?.name
            ?: existing?.originName
            ?: state.corridors?.origin?.name
            ?: state.selectedOriginStop?.name
            ?: lCtx().getString(R.string.label_start)
        val destName = route.stops.lastOrNull()?.name ?: state.destQuery.ifBlank { lCtx().getString(R.string.label_destination) }
        _uiState.update { it.copy(selectedJourneyRouteId = route.routeId) }
        if (existing != null) {
            JourneySessionBridge.updateRouteMidJourney(
                route = route,
                originName = originName,
                destinationName = destName,
                preserveProgress = false,
            )
            startJourneyServiceCommand()
        } else {
            launchJourneyService(route, originName, destName)
        }
    }

    fun openChangeJourneyLastStop() {
        val session = JourneySessionBridge.activeSession.value
        val activeRoute = session?.route
            ?: _uiState.value.journeyRouteOptions.firstOrNull { it.routeId == _uiState.value.selectedJourneyRouteId }
            ?: _uiState.value.journeyRouteOptions.firstOrNull()
            ?: return
        val currentIdx = (session?.estimate?.currentStopIndex ?: 0).coerceIn(0, (activeRoute.stops.size - 1).coerceAtLeast(0))
        val currentStop = activeRoute.stops.getOrNull(currentIdx) ?: activeRoute.stops.firstOrNull() ?: return

        journeyChangeOptionsJob?.cancel()
        journeyChangeSearchJob?.cancel()
        _uiState.update {
            it.copy(
                isChangeJourneyStopSheetOpen = true,
                journeyChangeStopQuery = "",
                journeyChangeStopSearchResults = emptyList(),
                isSearchingJourneyStops = false,
                journeyCurrentRouteFullStops = emptyList(),
                journeyReachableStopsFromCurrent = emptyList(),
                isLoadingJourneyChangeOptions = true,
                journeyChangeRouteError = null,
            )
        }
        val serverUrl = _uiState.value.serverUrl
        journeyChangeOptionsJob = viewModelScope.launch {
            coroutineScope {
                val detailsDeferred = async {
                    runCatching {
                        api.getBusDetails(
                            baseUrl = serverUrl,
                            routeId = activeRoute.routeId,
                            vehicleId = null,
                            originStopId = currentStop.stopId,
                            destQuery = null,
                        )
                    }.getOrNull()
                }
                val reachableDeferred = async {
                    runCatching {
                        api.reachableStops(
                            baseUrl = serverUrl,
                            originStopId = currentStop.stopId,
                            limit = 60,
                        )
                    }.getOrNull()
                }
                val details = detailsDeferred.await()
                val reachable = reachableDeferred.await()
                _uiState.update {
                    it.copy(
                        journeyCurrentRouteFullStops = details?.stops.orEmpty(),
                        journeyReachableStopsFromCurrent = reachable?.stops.orEmpty(),
                        isLoadingJourneyChangeOptions = false,
                    )
                }
            }
        }
    }

    fun dismissChangeJourneyLastStop() {
        journeyChangeOptionsJob?.cancel()
        journeyChangeSearchJob?.cancel()
        journeyChangeRouteJob?.cancel()
        _uiState.update {
            it.copy(
                isChangeJourneyStopSheetOpen = false,
                journeyChangeStopQuery = "",
                journeyChangeStopSearchResults = emptyList(),
                isSearchingJourneyStops = false,
                isLoadingJourneyChangeOptions = false,
                isUpdatingJourneyRoute = false,
                journeyChangeRouteError = null,
            )
        }
    }

    fun onJourneyChangeStopQueryChanged(query: String) {
        val trimmed = query.trim()
        _uiState.update {
            it.copy(
                journeyChangeStopQuery = query,
                isSearchingJourneyStops = trimmed.isNotEmpty(),
                journeyChangeRouteError = null,
            )
        }
        journeyChangeSearchJob?.cancel()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(journeyChangeStopSearchResults = emptyList(), isSearchingJourneyStops = false) }
            return
        }
        val session = JourneySessionBridge.activeSession.value
        val activeRoute = session?.route
            ?: _uiState.value.journeyRouteOptions.firstOrNull { it.routeId == _uiState.value.selectedJourneyRouteId }
        val currentIdx = (session?.estimate?.currentStopIndex ?: 0)
            .coerceIn(0, ((activeRoute?.stops?.size ?: 1) - 1).coerceAtLeast(0))
        val currentStopId = activeRoute?.stops?.getOrNull(currentIdx)?.stopId
        journeyChangeSearchJob = viewModelScope.launch {
            delay(200)
            try {
                val resp = api.searchStops(
                    baseUrl = _uiState.value.serverUrl,
                    query = trimmed,
                    limit = 25,
                    originStopId = currentStopId,
                )
                _uiState.update {
                    it.copy(
                        journeyChangeStopSearchResults = resp.stops,
                        isSearchingJourneyStops = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSearchingJourneyStops = false,
                        journeyChangeRouteError = if (isConnectivityFailure(e)) {
                            lCtx().getString(R.string.err_unable_reach_server)
                        } else {
                            lCtx().getString(R.string.err_could_not_load_journey)
                        },
                    )
                }
            }
        }
    }

    fun changeJourneyLastStop(newLastStop: StopDto) {
        val session = JourneySessionBridge.activeSession.value
        val activeRoute = session?.route
            ?: _uiState.value.journeyRouteOptions.firstOrNull { it.routeId == _uiState.value.selectedJourneyRouteId }
            ?: return
        val stops = activeRoute.stops
        if (stops.isEmpty()) return
        val currentIdx = (session?.estimate?.currentStopIndex ?: 0).coerceIn(0, stops.lastIndex)
        val currentStop = stops[currentIdx]
        if (newLastStop.stopId == currentStop.stopId) return

        val fullStops = _uiState.value.journeyCurrentRouteFullStops
        val curFullIdx = fullStops.indexOfFirst { it.isOriginStop || it.stopId == currentStop.stopId }
        val newFullIdx = fullStops.indexOfFirst { it.stopId == newLastStop.stopId }
        val isOnSameRouteDownstream = (stops.indexOfFirst { it.stopId == newLastStop.stopId } > currentIdx) ||
            (curFullIdx >= 0 && newFullIdx > curFullIdx)

        journeyChangeRouteJob?.cancel()
        _uiState.update { it.copy(isUpdatingJourneyRoute = true, journeyChangeRouteError = null) }

        val serverUrl = _uiState.value.serverUrl
        val cleanDestId = newLastStop.stopId.takeIf { it.isNotBlank() && !it.startsWith("q_") }
        journeyChangeRouteJob = viewModelScope.launch {
            try {
                if (isOnSameRouteDownstream) {
                    val sameResp = runCatching {
                        api.getJourneyRoute(
                            baseUrl = serverUrl,
                            originStopId = stops.first().stopId,
                            destQuery = newLastStop.name,
                            destStopId = cleanDestId,
                            routeIds = emptyList(),
                        )
                    }.getOrNull()
                    val sameRoute = sameResp?.routes?.firstOrNull { it.routeId == activeRoute.routeId }
                    if (sameRoute != null) {
                        val ordered = listOf(sameRoute) + sameResp.routes.filter { it.routeId != sameRoute.routeId }
                        val resolvedDest = sameRoute.stops.lastOrNull()?.name ?: newLastStop.name
                        _uiState.update {
                            it.copy(
                                journeyRouteOptions = ordered,
                                selectedJourneyRouteId = sameRoute.routeId,
                                destQuery = resolvedDest,
                                selectedDestStop = newLastStop,
                                destPreAlertEnabled = false,
                                isUpdatingJourneyRoute = false,
                                isChangeJourneyStopSheetOpen = false,
                                journeyChangeStopQuery = "",
                                journeyChangeStopSearchResults = emptyList(),
                                journeyChangeRouteError = null,
                            )
                        }
                        if (session != null) {
                            JourneySessionBridge.updateRouteMidJourney(
                                route = sameRoute,
                                originName = session.originName,
                                destinationName = resolvedDest,
                                preserveProgress = true,
                            )
                            startJourneyServiceCommand()
                        } else {
                            launchJourneyService(sameRoute, stops.first().name, resolvedDest)
                        }
                        TelemetryManager.trackEvent(
                            "journey_route_changed",
                            mapOf("mode" to "same_route_last_stop", "route" to sameRoute.routeNumber, "dest" to resolvedDest),
                        )
                        return@launch
                    }
                }

                // Switch route mid-journey from current stop to the new last stop
                val switchedResp = api.getJourneyRoute(
                    baseUrl = serverUrl,
                    originStopId = currentStop.stopId,
                    destQuery = newLastStop.name,
                    destStopId = cleanDestId,
                    routeIds = emptyList(),
                )
                val routes = switchedResp.routes
                if (routes.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isUpdatingJourneyRoute = false,
                            journeyChangeRouteError = switchedResp.error ?: lCtx().getString(
                                R.string.err_no_route_to_new_stop,
                                currentStop.name,
                                newLastStop.name,
                            ),
                        )
                    }
                    return@launch
                }
                val chosen = routes.first()
                val resolvedDest = chosen.stops.lastOrNull()?.name ?: newLastStop.name
                _uiState.update {
                    it.copy(
                        journeyRouteOptions = routes,
                        selectedJourneyRouteId = chosen.routeId,
                        destQuery = resolvedDest,
                        selectedDestStop = newLastStop,
                        destPreAlertEnabled = false,
                        isUpdatingJourneyRoute = false,
                        isChangeJourneyStopSheetOpen = false,
                        journeyChangeStopQuery = "",
                        journeyChangeStopSearchResults = emptyList(),
                        journeyChangeRouteError = null,
                    )
                }
                if (session != null) {
                    JourneySessionBridge.updateRouteMidJourney(
                        route = chosen,
                        originName = currentStop.name,
                        destinationName = resolvedDest,
                        preserveProgress = false,
                    )
                    startJourneyServiceCommand()
                } else {
                    launchJourneyService(chosen, currentStop.name, resolvedDest)
                }
                TelemetryManager.trackEvent(
                    "journey_route_changed",
                    mapOf("mode" to "switched_route", "route" to chosen.routeNumber, "dest" to resolvedDest),
                )
            } catch (e: Exception) {
                val msg = if (e.message?.startsWith("HTTP 404") == true) {
                    lCtx().getString(R.string.err_no_route_to_new_stop, currentStop.name, newLastStop.name)
                } else if (isConnectivityFailure(e)) {
                    lCtx().getString(R.string.err_unable_reach_server)
                } else {
                    lCtx().getString(R.string.err_could_not_load_journey)
                }
                _uiState.update {
                    it.copy(
                        isUpdatingJourneyRoute = false,
                        journeyChangeRouteError = msg,
                    )
                }
            }
        }
    }

    private fun startJourneyServiceCommand() {
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, JourneyTrackingService::class.java)
        runCatching {
            ContextCompat.startForegroundService(ctx, intent)
        }.onFailure { ex ->
            TelemetryManager.recordNonFatal(
                errorType = "JourneyFgsUpdateFailed",
                errorMessage = ex.message ?: "Failed to update JourneyTrackingService",
                throwable = ex,
                screen = "JOURNEY_TRACK",
            )
        }
    }

    private fun launchJourneyService(
        route: JourneyRouteOptionDto,
        originName: String,
        destName: String,
    ) {
        TelemetryManager.trackEvent(
            "journey_started",
            mapOf(
                "route" to route.routeNumber,
                "origin_name" to originName,
                "dest_name" to destName,
                "stops" to route.stops.size.toString(),
            ),
        )
        TelemetryManager.flushAsync(_uiState.value.serverUrl)
        val ctx = getApplication<Application>()
        _uiState.update { it.copy(destPreAlertEnabled = false) }
        JourneySessionBridge.configureSession(
            route = route,
            originName = originName,
            destinationName = destName,
            serverUrl = _uiState.value.serverUrl,
            destPreAlertEnabled = false,
        )
        val intent = Intent(ctx, JourneyTrackingService::class.java)
        runCatching {
            ContextCompat.startForegroundService(ctx, intent)
        }.onFailure { ex ->
            TelemetryManager.recordNonFatal(
                errorType = "JourneyFgsLaunchFailed",
                errorMessage = ex.message ?: "Failed to launch JourneyTrackingService",
                throwable = ex,
                screen = "JOURNEY_TRACK",
            )
        }
    }

    fun returnToUpcomingBusesFromJourney() {
        if (JourneySessionBridge.activeSession.value == null) {
            journeyLoadJob?.cancel()
        }
        val targetStep = _uiState.value.journeyReturnStep
        _uiState.update {
            it.copy(
                step = targetStep,
                isLoadingJourneyRoute = false,
                journeyError = null,
            )
        }
        if (targetStep == AppStep.MAIN_TRACK) {
            restartPolling()
        }
    }

    fun resumeActiveJourney() {
        val active = JourneySessionBridge.activeSession.value ?: return
        pollingJob?.cancel()
        val targetStep = if (active.transitMode == TransitMode.METRO) {
            AppStep.METRO_JOURNEY_RESULT
        } else {
            AppStep.JOURNEY_TRACK
        }
        _uiState.update {
            it.copy(
                step = targetStep,
                showSettingsScreen = false,
                showAboutScreen = false,
            )
        }
    }

    fun startMetroJourney(
        metroRoute: MetroJourneyRouteOptionDto,
        fromStation: MetroStationDetailsResponse,
        toStation: MetroStationDetailsResponse,
    ) {
        clearWatchedAlarm()
        pollingJob?.cancel()
        nearbyBusesJob?.cancel()
        journeyLoadJob?.cancel()
        JourneySessionBridge.clearCompletedSummary()

        val unifiedRoute = metroRouteToJourneyRouteOption(metroRoute)
        TelemetryManager.trackEvent(
            "metro_journey_started",
            mapOf(
                "route" to unifiedRoute.routeNumber,
                "from" to fromStation.name,
                "to" to toStation.name,
                "stops" to unifiedRoute.stops.size.toString(),
            ),
        )
        TelemetryManager.flushAsync(_uiState.value.serverUrl)
        val ctx = getApplication<Application>()
        _uiState.update {
            it.copy(
                step = AppStep.METRO_JOURNEY_RESULT,
                journeyReturnStep = AppStep.METRO_MAP,
                destPreAlertEnabled = true,
                journeySummary = null,
            )
        }
        JourneySessionBridge.configureSession(
            route = unifiedRoute,
            originName = fromStation.name,
            destinationName = toStation.name,
            serverUrl = _uiState.value.serverUrl,
            destPreAlertEnabled = true,
            transitMode = TransitMode.METRO,
            metroRoute = metroRoute,
            metroFromStation = fromStation,
            metroToStation = toStation,
        )
        val intent = Intent(ctx, JourneyTrackingService::class.java)
        runCatching {
            ContextCompat.startForegroundService(ctx, intent)
        }.onFailure { ex ->
            TelemetryManager.recordNonFatal(
                errorType = "MetroJourneyFgsLaunchFailed",
                errorMessage = ex.message ?: "Failed to launch Metro JourneyTrackingService",
                throwable = ex,
                screen = "METRO_JOURNEY_RESULT",
            )
        }
    }

    fun confirmJourneyArrival() {
        val ctx = getApplication<Application>()
        if (JourneySessionBridge.activeSession.value != null) {
            val intent = Intent(ctx, JourneyTrackingService::class.java).apply {
                action = JourneyTrackingService.ACTION_CONFIRM_ARRIVAL
            }
            ctx.startService(intent)
        }
    }

    fun dismissArrivalPrompt() {
        JourneySessionBridge.dismissArrivalPrompt()
    }

    private fun fetchBusEndContext(summary: JourneySummaryData) {
        val hasStop = summary.destinationStopId.isNotBlank() && !summary.destinationStopId.startsWith("q_")
        val hasCoords = summary.destinationLat != 0.0 || summary.destinationLon != 0.0
        if (!hasStop && !hasCoords) return
        val serverUrl = _uiState.value.serverUrl
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingBusEndContext = true) }
            runCatching {
                api.getStopEndContext(
                    baseUrl = serverUrl,
                    stopId = summary.destinationStopId.takeIf { hasStop },
                    lat = summary.destinationLat.takeIf { hasCoords },
                    lon = summary.destinationLon.takeIf { hasCoords },
                )
            }.onSuccess { ctxResp ->
                _uiState.update {
                    it.copy(
                        busEndContext = ctxResp,
                        isLoadingBusEndContext = false,
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isLoadingBusEndContext = false) }
            }
        }
    }

    fun toggleJourneyGpsPause() {
        val ctx = getApplication<Application>()
        if (JourneySessionBridge.activeSession.value != null) {
            val intent = Intent(ctx, JourneyTrackingService::class.java).apply {
                action = JourneyTrackingService.ACTION_TOGGLE_GPS_PAUSE
            }
            ctx.startService(intent)
        }
    }

    fun endJourney() {
        TelemetryManager.trackEvent("journey_ended", mapOf("reason" to "manual_end"))
        TelemetryManager.flushAsync(_uiState.value.serverUrl)
        val ctx = getApplication<Application>()
        if (JourneySessionBridge.activeSession.value != null) {
            val intent = Intent(ctx, JourneyTrackingService::class.java).apply {
                action = JourneyTrackingService.ACTION_END_JOURNEY
            }
            ctx.startService(intent)
        } else {
            JourneySessionBridge.clearCompletedSummary()
            _uiState.update {
                it.copy(
                    step = AppStep.MAIN_TRACK,
                    isLoadingJourneyRoute = false,
                    journeyError = null,
                )
            }
            restartPolling()
        }
    }

    fun closeJourneySummaryToTracker() {
        val lastMode = _uiState.value.journeySummary?.transitMode ?: TransitMode.BUS
        JourneySessionBridge.clearCompletedSummary()
        val targetStep = when {
            lastMode == TransitMode.METRO -> AppStep.HOME
            _uiState.value.journeyReturnStep == AppStep.JOURNEY_PLANNER -> AppStep.HOME
            else -> AppStep.MAIN_TRACK
        }
        _uiState.update {
            it.copy(
                journeySummary = null,
                busEndContext = null,
                step = targetStep,
            )
        }
        if (targetStep == AppStep.MAIN_TRACK) {
            restartPolling()
        }
    }

    fun startReturnTripFromSummary() {
        val state = _uiState.value
        val summary = state.journeySummary
        if (summary?.transitMode == TransitMode.METRO) {
            JourneySessionBridge.clearCompletedSummary()
            _uiState.update {
                it.copy(
                    journeySummary = null,
                    busEndContext = null,
                    step = AppStep.METRO_JOURNEY_PLANNER,
                )
            }
            return
        }
        val oldOrigin = state.corridors?.origin ?: state.selectedOriginStop
        val oldDest = state.selectedDestStop
            ?: state.activeJourneySession?.route?.stops?.lastOrNull()?.let {
                StopDto(stopId = it.stopId, name = it.name, lat = it.lat, lon = it.lon)
            }
            ?: summary?.let {
                StopDto(stopId = "q_${it.destinationName.lowercase()}", name = it.destinationName, lat = 0.0, lon = 0.0)
            }
        JourneySessionBridge.clearCompletedSummary()
        _uiState.update { it.copy(busEndContext = null) }
        if (oldOrigin != null && oldDest != null) {
            launchTripPair(
                SavedTripPair(
                    origin = oldDest,
                    dest = oldOrigin,
                    count = 1,
                    lastUsedMs = System.currentTimeMillis(),
                )
            )
        } else {
            _uiState.update { it.copy(journeySummary = null, step = AppStep.ROUTE_SETUP) }
        }
    }

    private fun startForegroundCellCollector() {
        viewModelScope.launch {
            var cachedStops: List<StopDto> = emptyList()
            var lastStopFetchLat = 0.0
            var lastStopFetchLon = 0.0
            var lastStopFetchMs = 0L
            var lastStopFetchAttemptMs = 0L

            delay(5_000L)
            while (isActive) {
                val ctx = getApplication<Application>()
                if (LocationHelper.hasFineLocationPermission(ctx) && LocationHelper.isSystemLocationEnabled(ctx)) {
                    val fix = LocationHelper.fetchCurrentLocation(ctx)
                    if (fix != null) {
                        val nowMs = System.currentTimeMillis()
                        val movedFromCache = if (lastStopFetchMs == 0L) {
                            Double.MAX_VALUE
                        } else {
                            JourneyPositionEstimator.approxDistM(lastStopFetchLat, lastStopFetchLon, fix.lat, fix.lon)
                        }
                        val attemptCooldownOk = (nowMs - lastStopFetchAttemptMs) > 120_000L
                        if (attemptCooldownOk && (movedFromCache > 400.0 || (nowMs - lastStopFetchMs) > 180_000L)) {
                            lastStopFetchAttemptMs = nowMs
                            runCatching {
                                api.nearbyStops(
                                    baseUrl = _uiState.value.serverUrl,
                                    lat = fix.lat,
                                    lon = fix.lon,
                                    radiusM = 1_200.0,
                                    limit = 30,
                                    reportErrors = false,
                                ).stops
                            }.onSuccess { stops ->
                                cachedStops = stops
                                lastStopFetchLat = fix.lat
                                lastStopFetchLon = fix.lon
                                lastStopFetchMs = nowMs
                            }
                        }

                        val nearStopIds = mutableListOf<String>()
                        for (st in cachedStops) {
                            if (JourneyPositionEstimator.approxDistM(fix.lat, fix.lon, st.lat, st.lon) <= 100.0) {
                                nearStopIds.add(st.stopId)
                            }
                        }
                        val metroStations = _uiState.value.metroNetwork?.stations.orEmpty()
                        for (ms in metroStations) {
                            if (JourneyPositionEstimator.approxDistM(fix.lat, fix.lon, ms.lat, ms.lon) <= 100.0) {
                                nearStopIds.add("metro:${ms.stopId}")
                            }
                        }

                        if (nearStopIds.isNotEmpty()) {
                            val cells = runCatching { CellTowerScanner.scanCells(ctx) }.getOrNull().orEmpty()
                            if (cells.isNotEmpty()) {
                                val store = CellTowerStore(JourneySessionBridge.cellStoreFile(ctx))
                                store.load()
                                val updated = store.recordObservation(
                                    lat = fix.lat,
                                    lon = fix.lon,
                                    observedCells = cells,
                                    nearbyStopIds = nearStopIds.distinct(),
                                    nowMs = nowMs,
                                )
                                if (updated > 0) {
                                    store.flushIfDirty(nowMs)
                                    refreshCellStoreStats()
                                }
                            }
                        }
                    }
                }
                delay(45_000L)
            }
        }
    }

    fun refreshCellStoreStats() {
        viewModelScope.launch {
            val store = CellTowerStore(JourneySessionBridge.cellStoreFile(getApplication()))
            store.load()
            _uiState.update { it.copy(cellStoreStats = store.stats()) }
        }
    }

    fun clearCellTowerData() {
        val store = CellTowerStore(JourneySessionBridge.cellStoreFile(getApplication()))
        store.clear()
        _uiState.update { it.copy(cellStoreStats = CellStoreStats(0, 0L)) }
    }

    // --- Home Hub & Tiles 1..4 Navigation ---

    fun openHomeScreen() {
        pollingJob?.cancel()
        nearbyBusesJob?.cancel()
        routeMapPollingJob?.cancel()
        _uiState.update {
            it.copy(
                step = AppStep.HOME,
                activeSetupField = null,
                selectedBus = null,
                busDetails = null,
                selectedNearbyBus = null,
                selectedNearbyBusDetails = null,
                errorMessage = null,
            )
        }
    }

    fun openTile1UpcomingBuses() {
        nearbyBusesJob?.cancel()
        routeMapPollingJob?.cancel()
        _uiState.update {
            it.copy(
                step = AppStep.ROUTE_SETUP,
                activeSetupField = null,
                errorMessage = null,
            )
        }
        val st = _uiState.value
        if (st.hasLocationPermission && st.selectedOriginStop == null && st.originGpsStops.isEmpty()) {
            fetchViaGps(autoSelectIfEmpty = true, showResults = false)
        } else {
            st.selectedOriginStop?.let { orig ->
                if (st.reachableDestStops.isEmpty() && !st.isLoadingReachableDests) {
                    fetchReachableDestinationsFor(orig.stopId)
                }
            }
        }
    }

    fun openTile2NearbyBuses() {
        pollingJob?.cancel()
        routeMapPollingJob?.cancel()
        loadMetroNetworkIfNeeded()
        val ctx = getApplication<Application>()
        val gpsAvailable = LocationHelper.hasLocationPermission(ctx) &&
            LocationHelper.isSystemLocationEnabled(ctx)
        val st = _uiState.value
        val defaultLabel = lCtx().getString(R.string.nearby_center_default)

        if (!gpsAvailable) {
            val lastGps = loadLastNearbyGps()
            _uiState.update {
                it.copy(
                    step = AppStep.NEARBY_BUSES_MAP,
                    nearbyBusesRadiusM = 5000,
                    nearbyMapZoomedOut = false,
                    isViewportPanMode = false,
                    nearbyCenterLat = lastGps?.first ?: 28.6329,
                    nearbyCenterLon = lastGps?.second ?: 77.2196,
                    nearbyCenterLabel = if (lastGps != null) {
                        lCtx().getString(R.string.nearby_center_last_gps)
                    } else {
                        defaultLabel
                    },
                    nearbyBusesError = null,
                    selectedNearbyBus = null,
                    selectedNearbyBusDetails = null,
                )
            }
            TelemetryManager.trackEvent("tile_opened", mapOf("tile" to "nearby_buses"))
            viewModelScope.launch {
                applyNearbyLocationFallback()
                _uiState.update {
                    it.copy(
                        nearbyBusesRadiusM = 5000,
                        nearbyMapZoomedOut = false,
                        isViewportPanMode = false,
                        nearbyRecenterSeq = it.nearbyRecenterSeq + 1,
                    )
                }
                restartNearbyBusesPolling()
            }
            return
        }

        val lastGps = loadLastNearbyGps()
        val initLat = st.gpsFix?.lat ?: lastGps?.first
        val initLon = st.gpsFix?.lon ?: lastGps?.second
        val initLabel = when {
            st.gpsFix != null -> lCtx().getString(R.string.nearby_center_gps)
            lastGps != null -> lCtx().getString(R.string.nearby_center_last_gps)
            else -> defaultLabel
        }
        _uiState.update {
            it.copy(
                step = AppStep.NEARBY_BUSES_MAP,
                nearbyBusesRadiusM = 5000,
                nearbyMapZoomedOut = false,
                isViewportPanMode = false,
                nearbyCenterLat = initLat,
                nearbyCenterLon = initLon,
                nearbyCenterLabel = initLabel,
                nearbyBusesError = null,
                selectedNearbyBus = null,
                selectedNearbyBusDetails = null,
            )
        }
        TelemetryManager.trackEvent("tile_opened", mapOf("tile" to "nearby_buses"))
        fetchGpsAndLoadNearbyBuses(forceRecenter = false)
    }

    private fun saveLastNearbyGps(lat: Double, lon: Double) {
        prefs.edit()
            .putString("nearby_last_gps_lat", lat.toString())
            .putString("nearby_last_gps_lon", lon.toString())
            .apply()
    }

    private fun loadLastNearbyGps(): Pair<Double, Double>? {
        val lat = prefs.getString("nearby_last_gps_lat", null)?.toDoubleOrNull() ?: return null
        val lon = prefs.getString("nearby_last_gps_lon", null)?.toDoubleOrNull() ?: return null
        if (lat == 0.0 && lon == 0.0) return null
        return lat to lon
    }

    private suspend fun estimateLocationFromCell(): Pair<Double, Double>? {
        val ctx = getApplication<Application>()
        val cells = runCatching { CellTowerScanner.scanCells(ctx) }.getOrNull() ?: return null
        if (cells.isEmpty()) return null
        val store = CellTowerStore(JourneySessionBridge.cellStoreFile(ctx))
        store.load()
        return store.estimateLatLon(cells)
    }

    private suspend fun applyNearbyLocationFallback() {
        val cellEst = estimateLocationFromCell()
        val lastGps = loadLastNearbyGps()
        val (lat, lon, label) = when {
            cellEst != null -> Triple(cellEst.first, cellEst.second, lCtx().getString(R.string.nearby_center_cell))
            lastGps != null -> Triple(lastGps.first, lastGps.second, lCtx().getString(R.string.nearby_center_last_gps))
            else -> Triple(28.6329, 77.2196, lCtx().getString(R.string.nearby_center_default))
        }
        _uiState.update {
            it.copy(
                nearbyCenterLat = lat,
                nearbyCenterLon = lon,
                nearbyCenterLabel = label,
            )
        }
    }

    fun fetchGpsAndLoadNearbyBuses(forceRecenter: Boolean = true) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            if (!LocationHelper.hasLocationPermission(ctx) || !LocationHelper.isSystemLocationEnabled(ctx)) {
                applyNearbyLocationFallback()
                _uiState.update {
                    it.copy(
                        isLoadingNearbyBuses = false,
                        nearbyBusesRadiusM = 5000,
                        nearbyMapZoomedOut = false,
                        isViewportPanMode = false,
                        nearbyRecenterSeq = it.nearbyRecenterSeq + 1,
                    )
                }
                restartNearbyBusesPolling()
                return@launch
            }
            if (!_uiState.value.isViewportPanMode || forceRecenter) {
                _uiState.update { it.copy(isLoadingNearbyBuses = true, nearbyBusesError = null) }
            }
            val fix = LocationHelper.fetchCurrentLocation(ctx)
            if (fix != null) {
                saveLastNearbyGps(fix.lat, fix.lon)
                val shouldRecenter = forceRecenter || !_uiState.value.isViewportPanMode
                _uiState.update {
                    if (shouldRecenter) {
                        it.copy(
                            gpsFix = fix,
                            nearbyBusesRadiusM = 5000,
                            nearbyMapZoomedOut = false,
                            isViewportPanMode = false,
                            nearbyCenterLat = fix.lat,
                            nearbyCenterLon = fix.lon,
                            nearbyCenterLabel = lCtx().getString(R.string.nearby_center_gps),
                            nearbyRecenterSeq = it.nearbyRecenterSeq + 1,
                        )
                    } else {
                        it.copy(gpsFix = fix)
                    }
                }
                if (!shouldRecenter) {
                    return@launch
                }
            } else if (!_uiState.value.isViewportPanMode) {
                applyNearbyLocationFallback()
                _uiState.update {
                    it.copy(
                        nearbyBusesRadiusM = 5000,
                        nearbyMapZoomedOut = false,
                        isViewportPanMode = false,
                        nearbyRecenterSeq = it.nearbyRecenterSeq + 1,
                    )
                }
            }
            restartNearbyBusesPolling()
        }
    }

    fun onNearbyMapViewportChanged(
        centerLat: Double,
        centerLon: Double,
        radiusM: Int,
        isZoomedOut: Boolean,
        userInitiated: Boolean = true,
    ) {
        val st = _uiState.value
        if (st.step != AppStep.NEARBY_BUSES_MAP) return
        if (!userInitiated && !st.isViewportPanMode && !isZoomedOut) {
            return
        }
        if (isZoomedOut) {
            if (!st.nearbyMapZoomedOut || st.nearbyBuses.isNotEmpty()) {
                nearbyBusesJob?.cancel()
                _uiState.update {
                    it.copy(
                        nearbyMapZoomedOut = true,
                        isViewportPanMode = it.isViewportPanMode || userInitiated,
                        nearbyBuses = emptyList(),
                        isLoadingNearbyBuses = false,
                        nearbyBusesError = null,
                    )
                }
            }
            return
        }

        val clampedRadiusM = radiusM.coerceIn(500, 5000)
        val prevLat = st.nearbyCenterLat ?: centerLat
        val prevLon = st.nearbyCenterLon ?: centerLon
        val movedM = JourneyPositionEstimator.approxDistM(prevLat, prevLon, centerLat, centerLon)
        val radiusChanged = kotlin.math.abs(clampedRadiusM - st.nearbyBusesRadiusM) >= 350
        val wasZoomedOut = st.nearbyMapZoomedOut

        val gpsDistM = st.gpsFix?.let {
            JourneyPositionEstimator.approxDistM(it.lat, it.lon, centerLat, centerLon)
        }
        val newLabel = if (gpsDistM != null && gpsDistM <= 250.0) {
            lCtx().getString(R.string.nearby_center_gps)
        } else {
            lCtx().getString(R.string.nearby_center_panned)
        }

        if (!wasZoomedOut && st.isViewportPanMode && movedM < 200.0 && !radiusChanged) {
            return
        }

        _uiState.update {
            it.copy(
                nearbyMapZoomedOut = false,
                isViewportPanMode = true,
                nearbyCenterLat = centerLat,
                nearbyCenterLon = centerLon,
                nearbyCenterLabel = newLabel,
                nearbyBusesRadiusM = clampedRadiusM,
                nearbyBuses = pruneNearbyBusesOutsideRadius(
                    buses = it.nearbyBuses,
                    centerLat = centerLat,
                    centerLon = centerLon,
                    radiusM = clampedRadiusM,
                ),
                isLoadingNearbyBuses = true,
                nearbyBusesError = null,
            )
        }
        restartNearbyBusesPolling(debounceMs = 250L)
    }

    fun setNearbyBusesRadius(radiusM: Int) {
        _uiState.update { it.copy(nearbyBusesRadiusM = radiusM) }
        restartNearbyBusesPolling()
    }

    fun setNearbyBusesFilter(filter: String) {
        _uiState.update { it.copy(nearbyBusesFilter = filter) }
    }

    fun setNearbyBusesCenterStop(stop: StopDto) {
        _uiState.update {
            it.copy(
                nearbyCenterLat = stop.lat,
                nearbyCenterLon = stop.lon,
                nearbyCenterLabel = stop.name,
                selectedNearbyBus = null,
                selectedNearbyBusDetails = null,
            )
        }
        restartNearbyBusesPolling()
    }

    fun refreshNearbyBusesNow() {
        if (!_uiState.value.nearbyMapZoomedOut) {
            restartNearbyBusesPolling()
        }
    }

    private fun restartNearbyBusesPolling(debounceMs: Long = 0L) {
        nearbyBusesJob?.cancel()
        if (_uiState.value.nearbyMapZoomedOut) return
        nearbyBusesJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            while (isActive && _uiState.value.step == AppStep.NEARBY_BUSES_MAP && !_uiState.value.nearbyMapZoomedOut) {
                fetchNearbyBusesOnce()
                delay(api.adaptivePollIntervalMs)
            }
        }
    }

    private suspend fun fetchNearbyBusesOnce() {
        val st = _uiState.value
        if (st.nearbyMapZoomedOut) return
        val lat = st.nearbyCenterLat ?: st.gpsFix?.lat ?: st.selectedOriginStop?.lat ?: 28.6329
        val lon = st.nearbyCenterLon ?: st.gpsFix?.lon ?: st.selectedOriginStop?.lon ?: 77.2196
        if (st.nearbyBuses.isEmpty()) {
            _uiState.update { it.copy(isLoadingNearbyBuses = true, nearbyBusesError = null) }
        }
        try {
            val resp = api.getNearbyBuses(
                baseUrl = st.serverUrl,
                lat = lat,
                lon = lon,
                radiusM = st.nearbyBusesRadiusM,
                limit = 80,
            )
            _uiState.update {
                if (it.nearbyMapZoomedOut) {
                    it.copy(nearbyBuses = emptyList(), isLoadingNearbyBuses = false, nearbyBusesError = null)
                } else {
                    it.copy(
                        nearbyBuses = resp.buses,
                        isLoadingNearbyBuses = false,
                        nearbyBusesError = null,
                    )
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _uiState.update {
                it.copy(
                    isLoadingNearbyBuses = false,
                    nearbyBusesError = if (isConnectivityFailure(e)) {
                        lCtx().getString(R.string.err_unable_reach_server)
                    } else {
                        e.message ?: lCtx().getString(R.string.err_failed_load_corridors)
                    },
                )
            }
        }
    }

    fun onNearbyBusClicked(bus: NearbyBusDto) {
        detailsJob?.cancel()
        _uiState.update {
            it.copy(
                selectedNearbyBus = bus,
                selectedNearbyBusDetails = null,
                isLoadingBusDetails = true,
                busDetailsError = null,
            )
        }
        detailsJob = viewModelScope.launch {
            try {
                val det = api.getBusDetails(
                    baseUrl = _uiState.value.serverUrl,
                    routeId = bus.routeId,
                    vehicleId = bus.vehicleId,
                    originStopId = null,
                    destQuery = null,
                )
                _uiState.update {
                    it.copy(
                        selectedNearbyBusDetails = det,
                        isLoadingBusDetails = false,
                        busDetailsError = det.error,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingBusDetails = false,
                        busDetailsError = e.message ?: lCtx().getString(R.string.err_could_not_load_bus_details),
                    )
                }
            }
        }
    }

    fun dismissNearbyBusDetails() {
        detailsJob?.cancel()
        _uiState.update {
            it.copy(
                selectedNearbyBus = null,
                selectedNearbyBusDetails = null,
                isLoadingBusDetails = false,
                busDetailsError = null,
            )
        }
    }

    // --- Tile 3: Bus Route Number Search & Details ---

    fun openTile3RouteSearch() {
        pollingJob?.cancel()
        nearbyBusesJob?.cancel()
        routeMapPollingJob?.cancel()
        _uiState.update { it.copy(step = AppStep.ROUTE_SEARCH) }
        TelemetryManager.trackEvent("tile_opened", mapOf("tile" to "route_search"))
        val q = _uiState.value.routeSearchQuery
        if (q.isNotBlank() && _uiState.value.routeSearchResults.isEmpty()) {
            onRouteSearchQueryChanged(q)
        }
    }

    fun onRouteSearchQueryChanged(query: String) {
        _uiState.update { it.copy(routeSearchQuery = query) }
        routeSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(routeSearchResults = emptyList(), isSearchingRoutes = false) }
            return
        }
        routeSearchJob = viewModelScope.launch {
            delay(200)
            _uiState.update { it.copy(isSearchingRoutes = true) }
            runCatching { api.searchRoutes(_uiState.value.serverUrl, trimmed, limit = 30) }
                .onSuccess { resp ->
                    _uiState.update { it.copy(routeSearchResults = resp.routes, isSearchingRoutes = false) }
                }
                .onFailure {
                    _uiState.update { it.copy(isSearchingRoutes = false) }
                }
        }
    }

    fun openRouteDetails(routeId: String, targetStep: AppStep = AppStep.ROUTE_DETAILS) {
        routeDetailsJob?.cancel()
        routeMapPollingJob?.cancel()
        val keepExisting = targetStep == AppStep.ROUTE_MAP && _uiState.value.selectedRouteDetails?.routeId == routeId
        _uiState.update {
            it.copy(
                step = targetStep,
                isLoadingRouteDetails = true,
                routeDetailsError = null,
                selectedRouteDetails = if (keepExisting) it.selectedRouteDetails else null,
            )
        }
        routeDetailsJob = viewModelScope.launch {
            try {
                val det = api.getBusDetails(
                    baseUrl = _uiState.value.serverUrl,
                    routeId = routeId,
                    vehicleId = null,
                    originStopId = null,
                    destQuery = null,
                )
                _uiState.update {
                    it.copy(
                        selectedRouteDetails = det,
                        isLoadingRouteDetails = false,
                        routeDetailsError = det.error,
                    )
                }
                if (targetStep == AppStep.ROUTE_MAP && _uiState.value.step == AppStep.ROUTE_MAP) {
                    restartRouteMapPolling()
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingRouteDetails = false,
                        routeDetailsError = e.message ?: lCtx().getString(R.string.err_could_not_load_bus_details),
                    )
                }
            }
        }
    }

    fun flipRouteDetailsDirection() {
        val rev = _uiState.value.selectedRouteDetails?.reverseRouteId
        if (!rev.isNullOrBlank()) {
            val targetStep = if (_uiState.value.step == AppStep.ROUTE_MAP) {
                AppStep.ROUTE_MAP
            } else {
                AppStep.ROUTE_DETAILS
            }
            openRouteDetails(rev, targetStep = targetStep)
        }
    }

    fun openRouteMap() {
        val details = _uiState.value.selectedRouteDetails ?: return
        pollingJob?.cancel()
        nearbyBusesJob?.cancel()
        loadMetroNetworkIfNeeded()
        _uiState.update {
            it.copy(
                step = AppStep.ROUTE_MAP,
                focusedRouteMapVehicleId = null,
                routeMapReturnStep = AppStep.ROUTE_DETAILS,
            )
        }
        TelemetryManager.trackEvent("route_map_opened", mapOf("route" to details.routeNumber))
        restartRouteMapPolling()
    }

    fun openApproachingBusMap(bus: ApproachingBusDto) {
        val returnStep = _uiState.value.step
        loadMetroNetworkIfNeeded()
        _uiState.update {
            it.copy(
                selectedBus = null,
                busDetails = null,
                busDetailsError = null,
                focusedRouteMapVehicleId = bus.vehicleId,
                routeMapReturnStep = returnStep,
            )
        }
        TelemetryManager.trackEvent("route_map_opened", mapOf("route" to bus.routeNumber, "vehicle_id" to bus.vehicleId))
        openRouteDetails(bus.routeId, targetStep = AppStep.ROUTE_MAP)
    }

    fun openScheduledAlertBusMap(routeId: String, vehicleId: String?, stopId: String?) {
        if (routeId.isBlank()) return
        loadMetroNetworkIfNeeded()
        val focusedVid = vehicleId?.takeIf { it.isNotBlank() }
        _uiState.update {
            it.copy(
                selectedBus = null,
                busDetails = null,
                busDetailsError = null,
                focusedRouteMapVehicleId = focusedVid,
                routeMapReturnStep = AppStep.HOME,
            )
        }
        TelemetryManager.trackEvent(
            "scheduled_alert_map_opened",
            mapOf(
                "route_id" to routeId,
                "vehicle_id" to (focusedVid ?: ""),
                "stop_id" to (stopId ?: ""),
            ),
        )
        openRouteDetails(routeId, targetStep = AppStep.ROUTE_MAP)
    }

    fun refreshRouteMapNow() {
        if (_uiState.value.step == AppStep.ROUTE_MAP) {
            restartRouteMapPolling()
        }
    }

    private fun restartRouteMapPolling() {
        routeMapPollingJob?.cancel()
        val routeId = _uiState.value.selectedRouteDetails?.routeId?.takeIf { it.isNotBlank() } ?: return
        routeMapPollingJob = viewModelScope.launch {
            while (isActive && _uiState.value.step == AppStep.ROUTE_MAP) {
                runCatching {
                    api.getBusDetails(
                        baseUrl = _uiState.value.serverUrl,
                        routeId = routeId,
                        vehicleId = null,
                        originStopId = null,
                        destQuery = null,
                    )
                }.onSuccess { det ->
                    if (_uiState.value.step == AppStep.ROUTE_MAP &&
                        _uiState.value.selectedRouteDetails?.routeId == routeId
                    ) {
                        _uiState.update {
                            it.copy(
                                selectedRouteDetails = det,
                                isLoadingRouteDetails = false,
                                routeDetailsError = det.error,
                            )
                        }
                    }
                }
                delay(api.adaptivePollIntervalMs)
            }
        }
    }

    fun backFromRouteMap() {
        routeMapPollingJob?.cancel()
        val target = _uiState.value.routeMapReturnStep
        _uiState.update {
            it.copy(
                step = target,
                focusedRouteMapVehicleId = null,
                routeMapReturnStep = AppStep.ROUTE_DETAILS,
            )
        }
        if (target == AppStep.MAIN_TRACK) {
            restartPolling()
        }
    }

    fun backFromRouteDetails() {
        routeDetailsJob?.cancel()
        routeMapPollingJob?.cancel()
        _uiState.update {
            it.copy(
                step = AppStep.ROUTE_SEARCH,
                selectedRouteDetails = null,
                isLoadingRouteDetails = false,
                routeDetailsError = null,
            )
        }
    }

    // --- Tile 4: Journey Planner ---

    fun openTile4JourneyPlanner() {
        pollingJob?.cancel()
        nearbyBusesJob?.cancel()
        routeMapPollingJob?.cancel()
        _uiState.update {
            it.copy(
                step = AppStep.JOURNEY_PLANNER,
                activeSetupField = null,
                errorMessage = null,
            )
        }
        TelemetryManager.trackEvent("tile_opened", mapOf("tile" to "journey_planner"))
        val st = _uiState.value
        if (st.hasLocationPermission && st.selectedOriginStop == null && st.originGpsStops.isEmpty()) {
            fetchViaGps(autoSelectIfEmpty = true, showResults = false)
        } else {
            st.selectedOriginStop?.let { orig ->
                if (st.reachableDestStops.isEmpty() && !st.isLoadingReachableDests) {
                    fetchReachableDestinationsFor(orig.stopId)
                }
            }
        }
    }

    fun launchJourneyFromPlanner() {
        val st = _uiState.value
        val origin = st.selectedOriginStop
        val destStop = st.selectedDestStop
        val destQ = st.destQuery.trim()
        if (origin == null || (destStop == null && destQ.isBlank())) {
            _uiState.update { it.copy(errorMessage = lCtx().getString(R.string.err_select_origin_dest)) }
            return
        }
        val target = destStop ?: StopDto(
            stopId = "q_${destQ.lowercase()}",
            name = destQ,
            lat = 0.0,
            lon = 0.0,
        )
        startJourney(routeIds = emptyList(), targetStop = target, returnStep = AppStep.JOURNEY_PLANNER)
    }

    // --- Tile 5: Metro Map, Station Details & Metro Journey Planner ---

    fun openTile5MetroMap() {
        pollingJob?.cancel()
        nearbyBusesJob?.cancel()
        routeMapPollingJob?.cancel()
        _uiState.update {
            it.copy(
                step = AppStep.METRO_MAP,
                errorMessage = null,
            )
        }
        TelemetryManager.trackEvent("tile_opened", mapOf("tile" to "metro_map"))
    }

    fun openMetroStationDetailsStep(returnStep: AppStep = AppStep.METRO_MAP) {
        _uiState.update {
            it.copy(
                step = AppStep.METRO_STATION_DETAILS,
                metroStationReturnStep = returnStep,
            )
        }
    }

    fun backFromMetroStationDetails() {
        _uiState.update { it.copy(step = it.metroStationReturnStep) }
    }

    fun openMetroJourneyPlannerStep() {
        _uiState.update { it.copy(step = AppStep.METRO_JOURNEY_PLANNER) }
    }

    fun openMetroJourneyResultStep() {
        _uiState.update { it.copy(step = AppStep.METRO_JOURNEY_RESULT) }
    }

    fun backToMetroMap() {
        _uiState.update { it.copy(step = AppStep.METRO_MAP) }
    }

    // --- Scheduled Bus Arrival Push Alerts ---

    fun openScheduleBusAlert(
        routeId: String,
        preselectedStopId: String? = null,
        returnStep: AppStep = _uiState.value.step,
    ) {
        val currentDetails = _uiState.value.selectedRouteDetails?.takeIf { it.routeId == routeId }
            ?: _uiState.value.busDetails?.takeIf { it.routeId == routeId }
        _uiState.update {
            it.copy(
                step = AppStep.SCHEDULE_BUS_ALERT,
                scheduleAlertReturnStep = returnStep,
                scheduleAlertDraftRouteDetails = currentDetails,
                scheduleAlertDraftPreselectedStopId = preselectedStopId,
                scheduledAlertError = null,
                scheduledAlertSuccess = null,
                isLoadingScheduledAlerts = true,
            )
        }
        PushTokenRegistrar.syncCurrentTokenAsync(getApplication(), _uiState.value.serverUrl)
        viewModelScope.launch {
            if (currentDetails == null) {
                runCatching {
                    api.getBusDetails(
                        baseUrl = _uiState.value.serverUrl,
                        routeId = routeId,
                        vehicleId = null,
                        originStopId = preselectedStopId,
                        destQuery = null,
                    )
                }.onSuccess { det ->
                    _uiState.update { it.copy(scheduleAlertDraftRouteDetails = det) }
                }.onFailure { e ->
                    _uiState.update {
                        it.copy(scheduledAlertError = e.message ?: lCtx().getString(R.string.err_could_not_load_bus_details))
                    }
                }
            }
            refreshScheduledAlertsInternal()
        }
    }

    fun flipScheduleAlertDirection() {
        val revId = _uiState.value.scheduleAlertDraftRouteDetails?.reverseRouteId?.takeIf { it.isNotBlank() } ?: return
        _uiState.update { it.copy(isLoadingScheduledAlerts = true, scheduledAlertError = null) }
        viewModelScope.launch {
            runCatching {
                api.getBusDetails(
                    baseUrl = _uiState.value.serverUrl,
                    routeId = revId,
                    vehicleId = null,
                    originStopId = null,
                    destQuery = null,
                )
            }.onSuccess { det ->
                _uiState.update {
                    it.copy(
                        scheduleAlertDraftRouteDetails = det,
                        scheduleAlertDraftPreselectedStopId = null,
                        isLoadingScheduledAlerts = false,
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isLoadingScheduledAlerts = false,
                        scheduledAlertError = e.message ?: lCtx().getString(R.string.err_could_not_load_bus_details),
                    )
                }
            }
        }
    }

    private suspend fun refreshScheduledAlertsInternal() {
        val uid = TelemetryManager.installIdOrNull() ?: return
        runCatching { api.getBusAlerts(_uiState.value.serverUrl, uid) }
            .onSuccess { resp ->
                _uiState.update {
                    it.copy(
                        scheduledAlerts = resp.alerts,
                        scheduledAlertsMaxActive = resp.maxActive,
                        isLoadingScheduledAlerts = false,
                    )
                }
            }
            .onFailure {
                _uiState.update { it.copy(isLoadingScheduledAlerts = false) }
            }
    }

    fun createScheduledBusAlert(
        routeId: String,
        stopId: String,
        scheduleMode: String,
        windowStartMin: Int,
        windowEndMin: Int,
        stopsBefore: Int,
        stopAfterFirst: Boolean,
    ) {
        val ctx = getApplication<Application>()
        TelemetryManager.init(ctx)
        val uid = TelemetryManager.installIdOrNull()
        if (uid.isNullOrBlank()) {
            _uiState.update { it.copy(scheduledAlertError = "Unable to initialize device ID") }
            return
        }
        PushTokenRegistrar.syncCurrentTokenAsync(ctx, _uiState.value.serverUrl)
        _uiState.update {
            it.copy(
                isSavingScheduledAlert = true,
                scheduledAlertError = null,
                scheduledAlertSuccess = null,
            )
        }
        viewModelScope.launch {
            runCatching {
                api.createBusAlert(
                    baseUrl = _uiState.value.serverUrl,
                    request = ScheduledBusAlertCreateRequest(
                        userId = uid,
                        routeId = routeId,
                        stopId = stopId,
                        scheduleMode = scheduleMode,
                        windowStartMin = windowStartMin,
                        windowEndMin = windowEndMin,
                        stopsBefore = stopsBefore,
                        stopAfterFirst = stopAfterFirst,
                    ),
                )
            }.onSuccess {
                refreshScheduledAlertsInternal()
                _uiState.update {
                    it.copy(
                        isSavingScheduledAlert = false,
                        scheduledAlertSuccess = "Alert saved! You'll be notified when your bus approaches.",
                    )
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        isSavingScheduledAlert = false,
                        scheduledAlertError = e.message?.removePrefix("HTTP 400: ") ?: "Failed to save alert",
                    )
                }
            }
        }
    }

    fun toggleScheduledBusAlert(alertId: Long, isActive: Boolean) {
        val uid = TelemetryManager.installIdOrNull() ?: return
        viewModelScope.launch {
            runCatching { api.toggleBusAlert(_uiState.value.serverUrl, alertId, uid, isActive) }
                .onSuccess { refreshScheduledAlertsInternal() }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(scheduledAlertError = e.message?.removePrefix("HTTP 400: ") ?: "Could not update alert")
                    }
                }
        }
    }

    fun deleteScheduledBusAlert(alertId: Long) {
        val uid = TelemetryManager.installIdOrNull() ?: return
        viewModelScope.launch {
            runCatching { api.deleteBusAlert(_uiState.value.serverUrl, alertId, uid) }
                .onSuccess { refreshScheduledAlertsInternal() }
        }
    }

    fun backFromScheduleBusAlert() {
        val target = _uiState.value.scheduleAlertReturnStep
        _uiState.update {
            it.copy(
                step = target,
                scheduledAlertError = null,
                scheduledAlertSuccess = null,
            )
        }
        if (target == AppStep.MAIN_TRACK) {
            restartPolling()
        }
    }

    val apiClient: CityZipApiClient
        get() = api

    fun refreshScheduledAlerts() {
        viewModelScope.launch { refreshScheduledAlertsInternal() }
    }

    fun openHelpAndComplaints() {
        _uiState.update { it.copy(step = AppStep.HELP_AND_COMPLAINTS) }
    }

    fun openAppFeedback() {
        _uiState.update { it.copy(step = AppStep.APP_FEEDBACK) }
    }
}

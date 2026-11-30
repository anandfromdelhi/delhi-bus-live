package com.delhibus.live.ui.corridor

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.delhibus.live.location.GpsFix
import com.delhibus.live.location.LocationHelper
import com.delhibus.live.model.ApproachingBusDto
import com.delhibus.live.model.BusDetailsResponse
import com.delhibus.live.model.CorridorsResponse
import com.delhibus.live.model.FrequentStopEntry
import com.delhibus.live.model.SavedTripPair
import com.delhibus.live.model.StopDto
import com.delhibus.live.model.WatchedBusAlarm
import com.delhibus.live.network.DelhiBusApiClient
import com.delhibus.live.notifications.BusAlarmNotifier
import com.delhibus.live.ui.theme.AppThemeMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

enum class AppStep {
    ORIGIN_SETUP,
    DESTINATION_SETUP,
    MAIN_TRACK,
}

@Immutable
data class CorridorUiState(
    val serverUrl: String = DEFAULT_SERVER_URL,
    val step: AppStep = AppStep.ORIGIN_SETUP,
    // Step 1 - Current Location (Origin)
    val originInputQuery: String = "",
    val selectedOriginStop: StopDto? = null,
    val originGpsStops: List<StopDto> = emptyList(),
    val originSearchResults: List<StopDto> = emptyList(),
    val frequentOriginOptions: List<StopDto> = emptyList(),
    val quickTrips: List<SavedTripPair> = emptyList(),
    val reverseLastTrip: SavedTripPair? = null,
    val isFetchingGps: Boolean = false,
    val isOriginGpsResultsVisible: Boolean = false,
    val isOriginSearching: Boolean = false,
    val gpsFix: GpsFix? = null,
    val hasLocationPermission: Boolean = false,
    // Step 2 - Destination
    val destQuery: String = "",
    val selectedDestStop: StopDto? = null,
    val nearbyDestStops: List<StopDto> = emptyList(),
    val reachableDestStops: List<StopDto> = emptyList(),
    val isLoadingReachableDests: Boolean = false,
    val destSearchResults: List<StopDto> = emptyList(),
    val frequentDestOptions: List<StopDto> = emptyList(),
    val isDestTypingActive: Boolean = false,
    val isDestSearching: Boolean = false,
    // Step 3 - Main Track & Live Polling
    val maxKm: Float = 7f,
    val corridors: CorridorsResponse? = null,
    val isLoading: Boolean = false,
    val isReconnecting: Boolean = false,
    val errorMessage: String? = null,
    val lastUpdatedLabel: String = "",
    val lastPollWallMs: Long = 0L,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val showSettingsScreen: Boolean = false,
    val showAboutScreen: Boolean = false,
    // Bus Detail Drawer & Arrival Alarm
    val selectedBus: ApproachingBusDto? = null,
    val busDetails: BusDetailsResponse? = null,
    val isLoadingBusDetails: Boolean = false,
    val busDetailsError: String? = null,
    val watchedAlarm: WatchedBusAlarm? = null,
)

private const val PREFS_NAME = "delhi_bus_prefs"
private const val KEY_SERVER_URL = "server_url"
private const val KEY_MIGRATED_RENDER = "migrated_render_v1"
private const val KEY_FREQ_ORIGINS = "freq_origins_v1"
private const val KEY_FREQ_DESTS = "freq_dests_v1"
private const val KEY_TRIP_PAIRS = "trip_pairs_v1"
private const val KEY_THEME_MODE = "theme_mode_v1"
const val DEFAULT_SERVER_URL = "https://delhi-bus-live-api.onrender.com"
private const val POLL_INTERVAL_MS = 8_000L

class CorridorViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val api = DelhiBusApiClient()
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

    init {
        _uiState.value.selectedOriginStop?.let { stop ->
            if (stop.lat != 0.0 && stop.lon != 0.0) {
                fetchNearbyStopsAround(stop.lat, stop.lon, updateOriginGpsList = false)
            }
        }
    }

    private fun resolveInitialServerUrl(): String {
        val saved = prefs.getString(KEY_SERVER_URL, null)
        if (!prefs.getBoolean(KEY_MIGRATED_RENDER, false)) {
            prefs.edit().putBoolean(KEY_MIGRATED_RENDER, true).apply()
            if (saved == null || saved == "http://192.168.0.104:8000") {
                prefs.edit().putString(KEY_SERVER_URL, DEFAULT_SERVER_URL).apply()
                return DEFAULT_SERVER_URL
            }
        }
        return saved ?: DEFAULT_SERVER_URL
    }

    private fun resolveThemeMode(): AppThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, null) ?: return AppThemeMode.SYSTEM
        return runCatching { AppThemeMode.valueOf(raw) }.getOrDefault(AppThemeMode.SYSTEM)
    }

    private fun buildInitialUiState(serverUrl: String, hasPermission: Boolean): CorridorUiState {
        return CorridorUiState(
            serverUrl = serverUrl,
            hasLocationPermission = hasPermission,
            frequentOriginOptions = freqOrigins.take(3).map { it.stop },
            quickTrips = sortedTripPairs(),
            reverseLastTrip = computeReverseTrip(),
            frequentDestOptions = freqDests.take(3).map { it.stop },
            themeMode = resolveThemeMode(),
        )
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

    fun onLocationPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(hasLocationPermission = granted) }
        if (granted) {
            fetchViaGps(autoSelectIfEmpty = true, showResults = false)
        }
    }

    fun fetchViaGps(autoSelectIfEmpty: Boolean = false, showResults: Boolean = !autoSelectIfEmpty) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isFetchingGps = true,
                    isOriginGpsResultsVisible = if (showResults) true else it.isOriginGpsResultsVisible,
                    errorMessage = null,
                )
            }
            val ctx = getApplication<Application>()
            val fix = LocationHelper.fetchCurrentLocation(ctx)
            if (fix == null) {
                _uiState.update {
                    it.copy(
                        isFetchingGps = false,
                        errorMessage = if (autoSelectIfEmpty) null else "Could not get GPS fix. You can still type your stop name.",
                    )
                }
                return@launch
            }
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
        _uiState.update { it.copy(isOriginGpsResultsVisible = false, errorMessage = null) }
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
                val originCandidates = nearby.stops.take(10)
                _uiState.update { state ->
                    val newOrigin = if (autoSelectOrigin) {
                        originCandidates.firstOrNull() ?: state.selectedOriginStop
                    } else {
                        state.selectedOriginStop
                    }
                    state.copy(
                        isFetchingGps = false,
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
                        errorMessage = "Failed to load nearby stops (${_uiState.value.serverUrl}): ${e.message}",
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
                selectedOriginStop = if (query.isBlank()) null else it.selectedOriginStop,
                isOriginSearching = trimmed.isNotEmpty(),
                errorMessage = if (trimmed.isEmpty()) null else it.errorMessage,
            )
        }
        originSearchJob?.cancel()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(originSearchResults = emptyList(), isOriginSearching = false) }
            return
        }
        originSearchJob = viewModelScope.launch {
            delay(200)
            try {
                val resp = api.searchStops(_uiState.value.serverUrl, trimmed, limit = 20)
                _uiState.update {
                    it.copy(
                        originSearchResults = resp.stops,
                        isOriginSearching = false,
                        errorMessage = null,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isOriginSearching = false,
                        errorMessage = "Origin search failed: ${e.message}",
                    )
                }
            }
        }
    }

    fun selectOriginStop(stop: StopDto, advanceToDestination: Boolean = true) {
        _uiState.update {
            it.copy(
                selectedOriginStop = stop,
                originInputQuery = stop.name,
                originSearchResults = emptyList(),
                isOriginGpsResultsVisible = false,
                isOriginSearching = false,
                reachableDestStops = emptyList(),
                errorMessage = null,
            )
        }
        fetchReachableDestinationsFor(stop.stopId)
        if (stop.lat != 0.0 && stop.lon != 0.0) {
            fetchNearbyStopsAround(stop.lat, stop.lon, updateOriginGpsList = false)
        }
        if (advanceToDestination) {
            goToDestinationStep()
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
            _uiState.update { it.copy(errorMessage = "Please select your current bus stop or fetch via GPS.") }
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
                step = AppStep.DESTINATION_SETUP,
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
                step = AppStep.ORIGIN_SETUP,
                originInputQuery = "",
                originSearchResults = emptyList(),
                isOriginGpsResultsVisible = false,
                isOriginSearching = false,
                selectedBus = null,
                busDetails = null,
                errorMessage = null,
            )
        }
    }

    fun onDestQueryChanged(query: String) {
        val trimmed = query.trim()
        _uiState.update {
            it.copy(
                destQuery = query,
                selectedDestStop = null,
                isDestTypingActive = query.isNotBlank(),
                isDestSearching = trimmed.isNotEmpty(),
                errorMessage = if (trimmed.isEmpty()) null else it.errorMessage,
            )
        }
        destSearchJob?.cancel()
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
                    destSearchResults = emptyList(),
                    isDestTypingActive = false,
                    isDestSearching = false,
                )
            }
            return
        }
        destSearchJob = viewModelScope.launch {
            delay(200)
            try {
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
                        isDestSearching = false,
                        errorMessage = null,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isDestSearching = false,
                        errorMessage = "Destination search failed: ${e.message}",
                    )
                }
            }
        }
    }

    fun selectDestStop(stop: StopDto) {
        _uiState.update {
            it.copy(
                selectedDestStop = stop,
                destQuery = stop.name,
                destSearchResults = emptyList(),
                isDestTypingActive = false,
            )
        }
        val st = _uiState.value
        if (st.selectedOriginStop != null || st.gpsFix != null) {
            openMainScreen()
        }
    }

    fun launchTripPair(pair: SavedTripPair) {
        val hasValidOriginId = pair.origin.stopId.isNotBlank() && !pair.origin.stopId.startsWith("q_")
        _uiState.update {
            it.copy(
                selectedOriginStop = if (hasValidOriginId) pair.origin else null,
                originInputQuery = pair.origin.name,
                selectedDestStop = pair.dest,
                destQuery = pair.dest.name,
                originSearchResults = emptyList(),
                destSearchResults = emptyList(),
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
                it.dest.name.equals(pair.dest.name, ignoreCase = true)
        }
        if (idx >= 0) {
            tripPairs[idx] = tripPairs[idx].copy(pinned = !tripPairs[idx].pinned)
            saveList(KEY_TRIP_PAIRS, tripPairs)
            _uiState.update { it.copy(quickTrips = sortedTripPairs()) }
        }
    }

    fun openMainScreen() {
        val state = _uiState.value
        if (state.destQuery.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter or pick a destination stop.") }
            return
        }
        if (state.selectedOriginStop == null && state.gpsFix == null) {
            _uiState.update { it.copy(errorMessage = "Please pick your current bus stop or fetch via GPS.") }
            return
        }

        state.selectedOriginStop?.let { recordFrequentOrigin(it) }
        val destToRecord = state.selectedDestStop ?: StopDto(
            stopId = "q_${state.destQuery.trim().lowercase()}",
            name = state.destQuery.trim(),
            lat = 0.0,
            lon = 0.0,
        )
        recordFrequentDest(destToRecord)

        val originForPair = state.selectedOriginStop ?: StopDto(
            stopId = "q_${state.originInputQuery.trim().ifBlank { "gps" }.lowercase()}",
            name = state.originInputQuery.trim().ifBlank { "GPS Stand" },
            lat = state.gpsFix?.lat ?: 0.0,
            lon = state.gpsFix?.lon ?: 0.0,
        )
        recordTripPair(originForPair, destToRecord)

        _uiState.update {
            it.copy(
                step = AppStep.MAIN_TRACK,
                corridors = null,
                errorMessage = null,
                isReconnecting = false,
                isDestTypingActive = false,
                frequentOriginOptions = freqOrigins.take(3).map { e -> e.stop },
                frequentDestOptions = freqDests.take(3).map { e -> e.stop },
                quickTrips = sortedTripPairs(),
                reverseLastTrip = computeReverseTrip(),
            )
        }
        restartPolling()
    }

    fun backToDestinationStep() {
        pollingJob?.cancel()
        val orig = _uiState.value.selectedOriginStop
        if (orig != null && _uiState.value.reachableDestStops.isEmpty() && !_uiState.value.isLoadingReachableDests) {
            fetchReachableDestinationsFor(orig.stopId)
        }
        _uiState.update {
            it.copy(
                step = AppStep.DESTINATION_SETUP,
                destQuery = "",
                selectedDestStop = null,
                destSearchResults = emptyList(),
                isDestTypingActive = false,
                isDestSearching = false,
                selectedBus = null,
                busDetails = null,
                errorMessage = null,
            )
        }
    }

    fun updateThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _uiState.update { it.copy(themeMode = mode) }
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

    fun toggleBusAlarm(bus: ApproachingBusDto) {
        val current = _uiState.value.watchedAlarm
        if (current != null && current.vehicleId == bus.vehicleId) {
            _uiState.update { it.copy(watchedAlarm = null) }
            return
        }
        val targetName = _uiState.value.corridors?.origin?.name
            ?: _uiState.value.selectedOriginStop?.name
            ?: "your bus stop"
        val alarm = WatchedBusAlarm(
            vehicleId = bus.vehicleId,
            routeId = bus.routeId,
            routeNumber = bus.routeNumber,
            targetStopName = targetName,
            triggered = false,
        )
        _uiState.update { it.copy(watchedAlarm = alarm) }
        BusAlarmNotifier.ensureChannel(getApplication())
        // Trigger immediately if already <= 1 stop / <= 0.5 km away
        if (bus.distanceKm <= 0.5 || bus.etaMinutes <= 2) {
            fireAlarmIfNeeded(alarm, bus)
        }
    }

    fun clearWatchedAlarm() {
        _uiState.update { it.copy(watchedAlarm = null) }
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
                val details = api.getBusDetails(
                    baseUrl = state.serverUrl,
                    routeId = bus.routeId,
                    vehicleId = bus.vehicleId,
                    originStopId = originId,
                    destQuery = state.destQuery.ifBlank { null },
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
                        busDetailsError = "Failed to load route stops: ${e.message}",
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
        if (_uiState.value.step == AppStep.MAIN_TRACK && _uiState.value.destQuery.isNotBlank()) {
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

    private fun recordTripPair(origin: StopDto, dest: StopDto) {
        val now = System.currentTimeMillis()
        val idx = tripPairs.indexOfFirst {
            it.origin.name.equals(origin.name, ignoreCase = true) &&
                it.dest.name.equals(dest.name, ignoreCase = true)
        }
        if (idx >= 0) {
            val prev = tripPairs[idx]
            tripPairs[idx] = prev.copy(
                origin = origin,
                dest = dest,
                count = prev.count + 1,
                lastUsedMs = now,
            )
        } else {
            tripPairs.add(SavedTripPair(origin = origin, dest = dest, count = 1, lastUsedMs = now))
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
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (isActive) {
                fetchCorridorsOnce()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private suspend fun fetchCorridorsOnce() {
        val state = _uiState.value
        val dest = state.destQuery.trim()
        if (dest.isEmpty()) return

        val originId = state.selectedOriginStop?.stopId
        val gps = state.gpsFix
        if (originId == null && gps == null) return

        _uiState.update { it.copy(isLoading = state.corridors == null) }
        try {
            val resp = api.getCorridors(
                baseUrl = state.serverUrl,
                destQuery = dest,
                originStopId = originId,
                lat = gps?.lat,
                lon = gps?.lon,
                maxKm = state.maxKm,
            )
            // Also update selectedOriginStop if server picked a real stop_id from reverse/GPS
            val resolvedOrigin = resp.origin
            _uiState.update {
                it.copy(
                    corridors = resp,
                    selectedOriginStop = resolvedOrigin ?: it.selectedOriginStop,
                    isLoading = false,
                    isReconnecting = false,
                    errorMessage = resp.error,
                    lastUpdatedLabel = timeFormat.format(Date()),
                    lastPollWallMs = System.currentTimeMillis(),
                )
            }
            checkWatchedBusAlarm(resp)
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isReconnecting = it.corridors != null,
                    errorMessage = if (it.corridors != null) {
                        "Reconnecting..."
                    } else {
                        "Cannot reach server (${state.serverUrl}): ${e.message}"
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
        if (match.distanceKm <= 0.5 || match.etaMinutes <= 2) {
            fireAlarmIfNeeded(alarm, match)
        }
    }

    private fun fireAlarmIfNeeded(alarm: WatchedBusAlarm, bus: ApproachingBusDto) {
        BusAlarmNotifier.triggerArrivalAlert(
            context = getApplication(),
            title = "Bus ${bus.routeNumber} arriving soon!",
            body = "${bus.vehicleId} is near ${bus.nearStop.ifBlank { alarm.targetStopName }} (~${bus.etaMinutes} min).",
        )
        _uiState.update { it.copy(watchedAlarm = alarm.copy(triggered = true)) }
    }
}

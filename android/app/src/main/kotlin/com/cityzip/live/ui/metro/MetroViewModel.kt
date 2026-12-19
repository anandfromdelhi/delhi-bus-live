package com.cityzip.live.ui.metro

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cityzip.live.location.LocationHelper
import com.cityzip.live.model.MetroJourneyResponse
import com.cityzip.live.model.MetroJourneyViewMode
import com.cityzip.live.model.MetroSchematicResponse
import com.cityzip.live.model.MetroSchematicStationDto
import com.cityzip.live.model.MetroStationDetailsResponse
import com.cityzip.live.model.MetroStationDto
import com.cityzip.live.model.PlaceSearchItemDto
import com.cityzip.live.model.SelectedPlace
import com.cityzip.live.network.CityZipApiClient
import kotlinx.coroutines.delay
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class MetroPlannerField {
    FROM,
    TO,
}

@Immutable
data class MetroUiState(
    val schematic: MetroSchematicResponse? = null,
    val isLoadingSchematic: Boolean = false,
    val schematicError: String? = null,
    val selectedLineKey: String? = null,
    val mapSearchQuery: String = "",
    val focusStationRequest: Pair<String, Long>? = null,
    // Station details
    val selectedStationDetails: MetroStationDetailsResponse? = null,
    val isLoadingStationDetails: Boolean = false,
    val stationDetailsError: String? = null,
    // Metro Journey Planner & Result
    val fromQuery: String = "",
    val toQuery: String = "",
    val selectedFromStation: MetroSchematicStationDto? = null,
    val selectedToStation: MetroSchematicStationDto? = null,
    val fromPlace: SelectedPlace? = null,
    val toPlace: SelectedPlace? = null,
    val fromPlaceResults: List<PlaceSearchItemDto> = emptyList(),
    val toPlaceResults: List<PlaceSearchItemDto> = emptyList(),
    val isSearchingPlaces: Boolean = false,
    val activePlannerField: MetroPlannerField? = null,
    val isFetchingGpsMetro: Boolean = false,
    val gpsNearestStation: MetroStationDto? = null,
    val journeyResponse: MetroJourneyResponse? = null,
    val selectedRouteIndex: Int = 0,
    val isPlanningJourney: Boolean = false,
    val journeyError: String? = null,
    val journeyViewMode: MetroJourneyViewMode = MetroJourneyViewMode.TRACK,
)

private const val SCHEMATIC_CACHE_FILE = "metro_schematic_cache_v3.json"
private const val SCHEMATIC_ASSET_FILE = "metro_schematic_fallback.json"

class MetroViewModel(application: Application) : AndroidViewModel(application) {
    private val api = CityZipApiClient()
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val _uiState = MutableStateFlow(MetroUiState())
    val uiState: StateFlow<MetroUiState> = _uiState.asStateFlow()

    private val detailsCache = HashMap<String, MetroStationDetailsResponse>()
    private var schematicJob: Job? = null
    private var detailsJob: Job? = null
    private var journeyJob: Job? = null
    private var placeSearchJob: Job? = null

    fun ensureSchematicLoaded(serverUrl: String) {
        if (_uiState.value.schematic != null || schematicJob?.isActive == true) return
        schematicJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSchematic = true, schematicError = null) }

            // 1. Instant load from disk cache or bundled asset (works underground with zero signal)
            val localSchematic = loadLocalSchematic()
            if (localSchematic != null) {
                _uiState.update {
                    it.copy(
                        schematic = localSchematic,
                        isLoadingSchematic = false,
                    )
                }
            }

            // 2. Refresh silently from backend when connected (don't downgrade a newer bundled schematic)
            runCatching { api.getMetroSchematic(serverUrl) }
                .onSuccess { remote ->
                    val currentCount = _uiState.value.schematic?.stations?.size ?: 0
                    if (remote.stations.isNotEmpty() && remote.stations.size >= currentCount) {
                        _uiState.update {
                            it.copy(
                                schematic = remote,
                                isLoadingSchematic = false,
                                schematicError = null,
                            )
                        }
                        saveSchematicToCache(remote)
                    }
                }
                .onFailure { err ->
                    if (_uiState.value.schematic == null) {
                        _uiState.update {
                            it.copy(
                                isLoadingSchematic = false,
                                schematicError = err.message ?: "Unable to load Metro map",
                            )
                        }
                    }
                }
        }
    }

    private suspend fun loadLocalSchematic(): MetroSchematicResponse? = withContext(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val assetSchematic = runCatching {
            ctx.assets.open(SCHEMATIC_ASSET_FILE).bufferedReader().use { reader ->
                json.decodeFromString<MetroSchematicResponse>(reader.readText())
            }
        }.getOrNull()?.takeIf { it.stations.isNotEmpty() }

        val cachedFile = File(ctx.filesDir, SCHEMATIC_CACHE_FILE)
        val cachedSchematic = if (cachedFile.isFile) {
            runCatching {
                json.decodeFromString<MetroSchematicResponse>(cachedFile.readText())
            }.getOrNull()?.takeIf { it.stations.isNotEmpty() }
        } else {
            null
        }

        when {
            cachedSchematic != null && assetSchematic != null ->
                if (cachedSchematic.stations.size > assetSchematic.stations.size) cachedSchematic else assetSchematic
            else -> cachedSchematic ?: assetSchematic
        }
    }

    private suspend fun saveSchematicToCache(data: MetroSchematicResponse) = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(getApplication<Application>().filesDir, SCHEMATIC_CACHE_FILE)
            file.writeText(json.encodeToString(data))
        }
    }

    fun selectLineFilter(lineKey: String?) {
        _uiState.update {
            val next = if (it.selectedLineKey == lineKey) null else lineKey
            it.copy(selectedLineKey = next)
        }
    }

    fun onMapSearchQueryChanged(query: String) {
        _uiState.update { it.copy(mapSearchQuery = query) }
    }

    fun focusStationOnMap(station: MetroSchematicStationDto) {
        _uiState.update {
            it.copy(
                mapSearchQuery = "",
                selectedLineKey = null,
                focusStationRequest = station.stopId to System.currentTimeMillis(),
            )
        }
    }

    fun filterStationsLocally(query: String, limit: Int = 80): List<MetroSchematicStationDto> {
        val stations = _uiState.value.schematic?.stations.orEmpty()
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            return stations
                .sortedWith(compareBy<MetroSchematicStationDto> { it.priorityTier }.thenBy { it.name })
                .take(limit)
        }
        val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() && it != "metro" }
        val exact = mutableListOf<MetroSchematicStationDto>()
        val prefix = mutableListOf<MetroSchematicStationDto>()
        val contains = mutableListOf<MetroSchematicStationDto>()
        for (st in stations) {
            val nl = st.name.lowercase()
            val cl = st.stationCode.lowercase()
            when {
                nl == q || cl == q -> exact.add(st)
                nl.startsWith(q) -> prefix.add(st)
                tokens.isNotEmpty() && tokens.all { nl.contains(it) } -> contains.add(st)
            }
        }
        return (exact + prefix + contains).take(limit)
    }

    fun openStationDetails(serverUrl: String, stopId: String) {
        val schematicStation = _uiState.value.schematic?.stations?.firstOrNull { it.stopId == stopId }
        val cached = detailsCache[stopId]
        if (cached != null) {
            _uiState.update {
                it.copy(
                    selectedStationDetails = cached,
                    isLoadingStationDetails = false,
                    stationDetailsError = null,
                )
            }
            return
        }

        // Seed instant placeholder from schematic while fetching full timings/gates
        val fallback = schematicStation?.let { st ->
            MetroStationDetailsResponse(
                stopId = st.stopId,
                name = st.name,
                lat = st.lat,
                lon = st.lon,
                schematicX = st.x,
                schematicY = st.y,
                stationCode = st.stationCode,
                isInterchange = st.isInterchange,
                lines = st.lines,
            )
        }

        _uiState.update {
            it.copy(
                selectedStationDetails = fallback,
                isLoadingStationDetails = true,
                stationDetailsError = null,
            )
        }

        detailsJob?.cancel()
        detailsJob = viewModelScope.launch {
            runCatching { api.getMetroStationDetails(serverUrl, stopId) }
                .onSuccess { details ->
                    detailsCache[stopId] = details
                    _uiState.update {
                        it.copy(
                            selectedStationDetails = details,
                            isLoadingStationDetails = false,
                            stationDetailsError = null,
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingStationDetails = false,
                            stationDetailsError = err.message ?: "Could not load full station details",
                        )
                    }
                }
        }
    }

    fun preparePlannerFromStation(station: MetroStationDetailsResponse, asOrigin: Boolean) {
        val schemSt = _uiState.value.schematic?.stations?.firstOrNull { it.stopId == station.stopId }
            ?: MetroSchematicStationDto(
                stopId = station.stopId,
                name = station.name,
                x = station.schematicX,
                y = station.schematicY,
                lat = station.lat,
                lon = station.lon,
                stationCode = station.stationCode,
                isInterchange = station.isInterchange,
                lines = station.lines,
            )
        _uiState.update { st ->
            if (asOrigin) {
                st.copy(
                    selectedFromStation = schemSt,
                    fromQuery = schemSt.name,
                    activePlannerField = null,
                    journeyError = null,
                )
            } else {
                st.copy(
                    selectedToStation = schemSt,
                    toQuery = schemSt.name,
                    activePlannerField = null,
                    journeyError = null,
                )
            }
        }
    }

    fun setActivePlannerField(field: MetroPlannerField?) {
        _uiState.update { it.copy(activePlannerField = field) }
    }

    fun clearFromStation() {
        _uiState.update {
            it.copy(
                fromQuery = "",
                selectedFromStation = null,
                fromPlace = null,
                fromPlaceResults = emptyList(),
                journeyError = null,
            )
        }
    }

    fun clearToStation() {
        _uiState.update {
            it.copy(
                toQuery = "",
                selectedToStation = null,
                toPlace = null,
                toPlaceResults = emptyList(),
                journeyError = null,
            )
        }
    }

    fun onFromQueryChanged(query: String, serverUrl: String = "") {
        val trimmed = query.trim()
        _uiState.update {
            it.copy(
                fromQuery = query,
                selectedFromStation = if (it.selectedFromStation?.name == query) it.selectedFromStation else null,
                fromPlace = if (it.fromPlace?.label == query) it.fromPlace else null,
                journeyError = null,
                isSearchingPlaces = trimmed.length >= 2 && serverUrl.isNotBlank(),
            )
        }
        placeSearchJob?.cancel()
        if (trimmed.length < 2 || serverUrl.isBlank()) {
            _uiState.update { it.copy(fromPlaceResults = emptyList(), isSearchingPlaces = false) }
            return
        }
        placeSearchJob = viewModelScope.launch {
            delay(250)
            val res = runCatching { api.searchPlaces(serverUrl, trimmed, mode = "metro", limit = 15) }.getOrNull()
            _uiState.update {
                it.copy(
                    fromPlaceResults = res?.results.orEmpty(),
                    isSearchingPlaces = false,
                )
            }
        }
    }

    fun onToQueryChanged(query: String, serverUrl: String = "") {
        val trimmed = query.trim()
        _uiState.update {
            it.copy(
                toQuery = query,
                selectedToStation = if (it.selectedToStation?.name == query) it.selectedToStation else null,
                toPlace = if (it.toPlace?.label == query) it.toPlace else null,
                journeyError = null,
                isSearchingPlaces = trimmed.length >= 2 && serverUrl.isNotBlank(),
            )
        }
        placeSearchJob?.cancel()
        if (trimmed.length < 2 || serverUrl.isBlank()) {
            _uiState.update { it.copy(toPlaceResults = emptyList(), isSearchingPlaces = false) }
            return
        }
        placeSearchJob = viewModelScope.launch {
            delay(250)
            val res = runCatching { api.searchPlaces(serverUrl, trimmed, mode = "metro", limit = 15) }.getOrNull()
            _uiState.update {
                it.copy(
                    toPlaceResults = res?.results.orEmpty(),
                    isSearchingPlaces = false,
                )
            }
        }
    }

    fun selectFromStation(station: MetroSchematicStationDto) {
        _uiState.update {
            it.copy(
                selectedFromStation = station,
                fromPlace = null,
                fromPlaceResults = emptyList(),
                fromQuery = station.name,
                activePlannerField = null,
                journeyError = null,
            )
        }
    }

    fun selectToStation(station: MetroSchematicStationDto) {
        _uiState.update {
            it.copy(
                selectedToStation = station,
                toPlace = null,
                toPlaceResults = emptyList(),
                toQuery = station.name,
                activePlannerField = null,
                journeyError = null,
            )
        }
    }

    fun selectFromPlace(place: SelectedPlace) {
        _uiState.update {
            it.copy(
                selectedFromStation = null,
                fromPlace = place,
                fromPlaceResults = emptyList(),
                fromQuery = place.label,
                activePlannerField = null,
                journeyError = null,
            )
        }
    }

    fun selectToPlace(place: SelectedPlace) {
        _uiState.update {
            it.copy(
                selectedToStation = null,
                toPlace = place,
                toPlaceResults = emptyList(),
                toQuery = place.label,
                activePlannerField = null,
                journeyError = null,
            )
        }
    }

    fun selectFromPlaceItem(item: PlaceSearchItemDto) {
        if (item.kind == "metro_station" && item.stopId.isNotBlank()) {
            val st = _uiState.value.schematic?.stations?.firstOrNull { it.stopId == item.stopId }
                ?: MetroSchematicStationDto(
                    stopId = item.stopId,
                    name = item.name,
                    x = 500.0,
                    y = 500.0,
                    lat = item.lat,
                    lon = item.lon,
                    stationCode = item.stationCode,
                    isInterchange = item.isInterchange,
                    lines = item.lines,
                )
            selectFromStation(st)
        } else {
            selectFromPlace(SelectedPlace(label = item.name, subtitle = item.subtitle, lat = item.lat, lon = item.lon, kind = item.kind))
        }
    }

    fun selectToPlaceItem(item: PlaceSearchItemDto) {
        if (item.kind == "metro_station" && item.stopId.isNotBlank()) {
            val st = _uiState.value.schematic?.stations?.firstOrNull { it.stopId == item.stopId }
                ?: MetroSchematicStationDto(
                    stopId = item.stopId,
                    name = item.name,
                    x = 500.0,
                    y = 500.0,
                    lat = item.lat,
                    lon = item.lon,
                    stationCode = item.stationCode,
                    isInterchange = item.isInterchange,
                    lines = item.lines,
                )
            selectToStation(st)
        } else {
            selectToPlace(SelectedPlace(label = item.name, subtitle = item.subtitle, lat = item.lat, lon = item.lon, kind = item.kind))
        }
    }

    fun swapPlannerStations() {
        _uiState.update {
            it.copy(
                selectedFromStation = it.selectedToStation,
                selectedToStation = it.selectedFromStation,
                fromPlace = it.toPlace,
                toPlace = it.fromPlace,
                fromQuery = it.toQuery,
                toQuery = it.fromQuery,
                journeyError = null,
            )
        }
    }

    fun fetchNearestMetroViaGps(serverUrl: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingGpsMetro = true, journeyError = null) }
            val fix = LocationHelper.fetchCurrentLocation(getApplication())
            if (fix == null) {
                _uiState.update {
                    it.copy(
                        isFetchingGpsMetro = false,
                        journeyError = "Unable to detect GPS location right now.",
                    )
                }
                return@launch
            }
            val localNearest = _uiState.value.schematic?.stations?.minByOrNull { st ->
                val dLat = st.lat - fix.lat
                val dLon = st.lon - fix.lon
                dLat * dLat + dLon * dLon
            }
            if (localNearest != null) {
                _uiState.update {
                    it.copy(
                        selectedFromStation = localNearest,
                        fromQuery = localNearest.name,
                        activePlannerField = null,
                        isFetchingGpsMetro = false,
                    )
                }
            } else {
                runCatching { api.getNearbyMetroStations(serverUrl, fix.lat, fix.lon, radiusM = 5000, limit = 1) }
                    .onSuccess { res ->
                        val hit = res.stations.firstOrNull()
                        val mapped = hit?.let { dto ->
                            MetroSchematicStationDto(
                                stopId = dto.stopId,
                                name = dto.name,
                                x = 500.0,
                                y = 500.0,
                                lat = dto.lat,
                                lon = dto.lon,
                                stationCode = dto.stationCode,
                                isInterchange = dto.isInterchange,
                                lines = dto.lines,
                            )
                        }
                        _uiState.update {
                            it.copy(
                                selectedFromStation = mapped ?: it.selectedFromStation,
                                fromQuery = mapped?.name ?: it.fromQuery,
                                isFetchingGpsMetro = false,
                            )
                        }
                    }
                    .onFailure {
                        _uiState.update { it.copy(isFetchingGpsMetro = false) }
                    }
            }
        }
    }

    fun planRouteDirectly(
        serverUrl: String,
        fromStationId: String,
        toStationId: String,
        defaultViewMode: MetroJourneyViewMode = MetroJourneyViewMode.TRACK,
        onSuccess: () -> Unit,
    ) {
        _uiState.update {
            it.copy(
                isPlanningJourney = true,
                journeyError = null,
                selectedRouteIndex = 0,
                journeyViewMode = defaultViewMode,
            )
        }
        journeyJob?.cancel()
        journeyJob = viewModelScope.launch {
            runCatching {
                api.planMetroJourney(
                    baseUrl = serverUrl,
                    fromStationId = fromStationId,
                    toStationId = toStationId,
                )
            }
                .onSuccess { res ->
                    _uiState.update {
                        it.copy(
                            journeyResponse = res,
                            selectedRouteIndex = 0,
                            isPlanningJourney = false,
                            journeyError = null,
                        )
                    }
                    onSuccess()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isPlanningJourney = false,
                            journeyError = err.message ?: "Unable to plan Metro route right now.",
                        )
                    }
                }
        }
    }

    fun submitJourneyPlan(
        serverUrl: String,
        defaultViewMode: MetroJourneyViewMode = MetroJourneyViewMode.TRACK,
        onSuccess: () -> Unit,
    ) {
        val st = _uiState.value
        val fromPlace = st.fromPlace
        val toPlace = st.toPlace
        val from = if (fromPlace == null) {
            st.selectedFromStation ?: filterStationsLocally(st.fromQuery, limit = 1).firstOrNull()
        } else null
        val to = if (toPlace == null) {
            st.selectedToStation ?: filterStationsLocally(st.toQuery, limit = 1).firstOrNull()
        } else null

        val hasFrom = from != null || fromPlace != null
        val hasTo = to != null || toPlace != null
        if (!hasFrom || !hasTo) {
            _uiState.update { it.copy(journeyError = "Please select valid starting and destination stations or locations.") }
            return
        }
        if (from != null && to != null && from.stopId == to.stopId) {
            _uiState.update { it.copy(journeyError = "Starting and destination stations must be different.") }
            return
        }

        _uiState.update {
            it.copy(
                selectedFromStation = from,
                selectedToStation = to,
                fromQuery = fromPlace?.label ?: from?.name ?: it.fromQuery,
                toQuery = toPlace?.label ?: to?.name ?: it.toQuery,
                activePlannerField = null,
                isPlanningJourney = true,
                journeyError = null,
                selectedRouteIndex = 0,
                journeyViewMode = defaultViewMode,
            )
        }

        journeyJob?.cancel()
        journeyJob = viewModelScope.launch {
            runCatching {
                api.planMetroJourney(
                    baseUrl = serverUrl,
                    fromStationId = from?.stopId,
                    toStationId = to?.stopId,
                    fromLat = fromPlace?.lat,
                    fromLon = fromPlace?.lon,
                    fromLabel = fromPlace?.label.orEmpty(),
                    toLat = toPlace?.lat,
                    toLon = toPlace?.lon,
                    toLabel = toPlace?.label.orEmpty(),
                )
            }
                .onSuccess { res ->
                    _uiState.update {
                        it.copy(
                            journeyResponse = res,
                            selectedRouteIndex = 0,
                            isPlanningJourney = false,
                            journeyError = null,
                        )
                    }
                    onSuccess()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isPlanningJourney = false,
                            journeyError = err.message ?: "Unable to plan Metro route right now.",
                        )
                    }
                }
        }
    }

    fun selectRouteOption(index: Int) {
        _uiState.update { it.copy(selectedRouteIndex = index) }
    }

    fun setJourneyViewMode(mode: MetroJourneyViewMode) {
        _uiState.update { it.copy(journeyViewMode = mode) }
    }
}

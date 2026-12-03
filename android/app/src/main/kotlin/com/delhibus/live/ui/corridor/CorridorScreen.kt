package com.delhibus.live.ui.corridor

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delhibus.live.R
import com.delhibus.live.location.LocationHelper
import com.delhibus.live.model.ApproachingBusDto
import com.delhibus.live.model.BusDetailsResponse
import com.delhibus.live.model.CorridorsResponse
import com.delhibus.live.model.JourneyRouteOptionDto
import com.delhibus.live.model.RouteStopDetailDto
import com.delhibus.live.model.SampleCorridorData
import com.delhibus.live.model.StopDto
import com.delhibus.live.model.WatchedBusAlarm
import com.delhibus.live.ui.journey.JourneyEndScreen
import com.delhibus.live.ui.journey.JourneyTrackScreen
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.delhibus.live.ui.theme.AppThemeMode
import com.delhibus.live.ui.theme.BabyBlueIce
import com.delhibus.live.ui.theme.Celadon
import com.delhibus.live.ui.theme.DeepBlueAccent
import com.delhibus.live.ui.theme.DeepGreenAccent
import com.delhibus.live.ui.theme.DeepInk
import com.delhibus.live.ui.theme.DeepOrchidAccent
import com.delhibus.live.ui.theme.DeepPurpleAccent
import com.delhibus.live.ui.theme.DeepTealAccent
import com.delhibus.live.ui.theme.DelhiBusLiveTheme
import com.delhibus.live.ui.theme.ElectricAqua
import com.delhibus.live.ui.theme.Periwinkle
import com.delhibus.live.ui.theme.PinkOrchid
import com.delhibus.live.ui.theme.SkyBlueLight
import com.delhibus.live.ui.theme.SoftCyan
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun CorridorRoute(viewModel: CorridorViewModel = viewModel()) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingGpsUserTap by remember { mutableStateOf(false) }
    var pendingJourneyRouteIds by remember { mutableStateOf<List<String>?>(null) }
    var showBatterySaverDialog by remember { mutableStateOf(false) }
    var batterySaverTargetRouteIds by remember { mutableStateOf<List<String>>(emptyList()) }

    fun proceedBatteryCheckOrStart(routeIds: List<String>) {
        if (LocationHelper.isBatterySaverEnabled(context)) {
            batterySaverTargetRouteIds = routeIds
            showBatterySaverDialog = true
        } else {
            viewModel.startJourney(routeIds)
        }
    }

    val gpsSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) {
        val routeIds = pendingJourneyRouteIds
        pendingJourneyRouteIds = null
        if (routeIds != null) {
            proceedBatteryCheckOrStart(routeIds)
        }
    }

    fun checkGpsAndStartJourney(routeIds: List<String>) {
        val req = LocationSettingsRequest.Builder()
            .addLocationRequest(
                LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2_500L).build()
            )
            .setAlwaysShow(true)
            .build()

        LocationServices.getSettingsClient(context)
            .checkLocationSettings(req)
            .addOnSuccessListener {
                proceedBatteryCheckOrStart(routeIds)
            }
            .addOnFailureListener { exc ->
                if (exc is ResolvableApiException) {
                    pendingJourneyRouteIds = routeIds
                    runCatching {
                        gpsSettingsLauncher.launch(
                            IntentSenderRequest.Builder(exc.resolution).build()
                        )
                    }.onFailure {
                        pendingJourneyRouteIds = null
                        proceedBatteryCheckOrStart(routeIds)
                    }
                } else {
                    proceedBatteryCheckOrStart(routeIds)
                }
            }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        val fromTap = pendingGpsUserTap
        val journeyRoutes = pendingJourneyRouteIds
        pendingGpsUserTap = false
        viewModel.onLocationPermissionResult(ok)
        if (ok && fromTap) {
            viewModel.fetchViaGps(autoSelectIfEmpty = false, showResults = true)
        }
        if (journeyRoutes != null) {
            pendingJourneyRouteIds = null
            checkGpsAndStartJourney(journeyRoutes)
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (state.hasLocationPermission) {
            viewModel.fetchViaGps(autoSelectIfEmpty = true, showResults = false)
        }
    }

    if (showBatterySaverDialog) {
        AlertDialog(
            onDismissRequest = { showBatterySaverDialog = false },
            title = { Text("Turn Off Battery Saver") },
            text = {
                Text(
                    "Battery Saver is currently ON. It can restrict GPS and stop alerts during your journey. " +
                        "Turn it off for accurate live tracking."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBatterySaverDialog = false
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                        }
                        viewModel.startJourney(batterySaverTargetRouteIds)
                    }
                ) {
                    Text("Battery Saver Settings")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showBatterySaverDialog = false
                        viewModel.startJourney(batterySaverTargetRouteIds)
                    }
                ) {
                    Text("Continue Anyway")
                }
            },
        )
    }

    if (!state.showSettingsScreen && !state.showAboutScreen) {
        when (state.step) {
            AppStep.ORIGIN_SETUP -> Unit
            AppStep.DESTINATION_SETUP -> BackHandler { viewModel.backToOriginStep() }
            AppStep.MAIN_TRACK -> BackHandler { viewModel.backToDestinationStep() }
            AppStep.JOURNEY_TRACK -> Unit
            AppStep.JOURNEY_END -> Unit
        }
    }

    CorridorScreen(
        state = state,
        onOriginQueryChanged = viewModel::onOriginQueryChanged,
        onSelectOriginStop = { stop -> viewModel.selectOriginStop(stop, advanceToDestination = true) },
        onBackToOrigin = viewModel::backToOriginStep,
        onFetchViaGps = {
            if (state.hasLocationPermission) {
                viewModel.fetchViaGps(autoSelectIfEmpty = false, showResults = true)
            } else {
                pendingGpsUserTap = true
                permissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    )
                )
            }
        },
        onDismissOriginGpsResults = viewModel::dismissOriginGpsResults,
        onDestQueryChanged = viewModel::onDestQueryChanged,
        onSelectDestStop = viewModel::selectDestStop,
        onGoToMainScreen = viewModel::openMainScreen,
        onBackToSetup = viewModel::backToOriginStep,
        onSwitchRoad = viewModel::switchRoadSide,
        onRefreshNow = viewModel::refreshNow,
        onOpenSettings = {
            viewModel.refreshCellStoreStats()
            viewModel.setShowSettingsScreen(true)
        },
        onCloseSettings = { viewModel.setShowSettingsScreen(false) },
        onOpenAbout = { viewModel.setShowAboutScreen(true) },
        onCloseAbout = { viewModel.setShowAboutScreen(false) },
        onSelectThemeMode = viewModel::updateThemeMode,
        onClearCellStore = viewModel::clearCellTowerData,
        onBusClick = viewModel::onBusClicked,
        onDismissBusDetails = viewModel::onDismissBusDetails,
        onToggleBusAlarm = { bus ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            viewModel.toggleBusAlarm(bus)
        },
        onClearWatchedAlarm = viewModel::clearWatchedAlarm,
        onStartJourney = { routeIds ->
            val perms = buildList {
                if (!LocationHelper.hasFineLocationPermission(context)) {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (perms.isNotEmpty()) {
                pendingJourneyRouteIds = routeIds
                permissionLauncher.launch(perms.toTypedArray())
            } else {
                checkGpsAndStartJourney(routeIds)
            }
        },
        onSelectJourneyRouteOption = viewModel::selectJourneyRouteOption,
        onEndJourney = viewModel::endJourney,
        onCloseJourneySummary = viewModel::closeJourneySummaryToTracker,
        onPlanReturnJourney = viewModel::startReturnTripFromSummary,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CorridorScreen(
    state: CorridorUiState,
    onOriginQueryChanged: (String) -> Unit,
    onSelectOriginStop: (StopDto) -> Unit,
    onBackToOrigin: () -> Unit,
    onFetchViaGps: () -> Unit,
    onDismissOriginGpsResults: () -> Unit,
    onDestQueryChanged: (String) -> Unit,
    onSelectDestStop: (StopDto) -> Unit,
    onGoToMainScreen: () -> Unit,
    onBackToSetup: () -> Unit,
    onSwitchRoad: (StopDto) -> Unit,
    onRefreshNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onCloseAbout: () -> Unit,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onClearCellStore: () -> Unit,
    onBusClick: (ApproachingBusDto) -> Unit,
    onDismissBusDetails: () -> Unit,
    onToggleBusAlarm: (ApproachingBusDto) -> Unit,
    onClearWatchedAlarm: () -> Unit,
    onStartJourney: (List<String>) -> Unit,
    onSelectJourneyRouteOption: (JourneyRouteOptionDto) -> Unit,
    onEndJourney: () -> Unit,
    onCloseJourneySummary: () -> Unit,
    onPlanReturnJourney: () -> Unit,
) {
    when {
        state.showAboutScreen -> {
            AboutAppScreen(onBack = onCloseAbout)
        }
        state.showSettingsScreen -> {
            SettingsScreen(
                themeMode = state.themeMode,
                cellStoreStats = state.cellStoreStats,
                onSelectThemeMode = onSelectThemeMode,
                onClearCellStore = onClearCellStore,
                onOpenAbout = onOpenAbout,
                onBack = onCloseSettings,
            )
        }
        state.step == AppStep.ORIGIN_SETUP -> {
            OriginSetupScreen(
                state = state,
                onOriginQueryChanged = onOriginQueryChanged,
                onSelectOriginStop = onSelectOriginStop,
                onFetchViaGps = onFetchViaGps,
                onDismissOriginGpsResults = onDismissOriginGpsResults,
                onOpenSettings = onOpenSettings,
            )
        }
        state.step == AppStep.DESTINATION_SETUP -> {
            DestinationSetupScreen(
                state = state,
                onDestQueryChanged = onDestQueryChanged,
                onSelectDestStop = onSelectDestStop,
                onBackToOrigin = onBackToOrigin,
                onGoToMainScreen = onGoToMainScreen,
                onOpenSettings = onOpenSettings,
            )
        }
        state.step == AppStep.MAIN_TRACK -> {
            MainTrackScreen(
                state = state,
                onBackToSetup = onBackToSetup,
                onSwitchRoad = onSwitchRoad,
                onRefreshNow = onRefreshNow,
                onOpenSettings = onOpenSettings,
                onBusClick = onBusClick,
                onClearWatchedAlarm = onClearWatchedAlarm,
                onStartJourney = onStartJourney,
            )
        }
        state.step == AppStep.JOURNEY_TRACK -> {
            JourneyTrackScreen(
                routeOptions = state.journeyRouteOptions,
                selectedRouteId = state.selectedJourneyRouteId,
                isLoading = state.isLoadingJourneyRoute,
                error = state.journeyError,
                session = state.activeJourneySession,
                onSelectRouteOption = onSelectJourneyRouteOption,
                onEndJourney = onEndJourney,
            )
        }
        state.step == AppStep.JOURNEY_END -> {
            val summary = state.journeySummary
            if (summary != null) {
                JourneyEndScreen(
                    summary = summary,
                    onBackToTracker = onCloseJourneySummary,
                    onPlanReturnJourney = onPlanReturnJourney,
                )
            } else {
                onCloseJourneySummary()
            }
        }
    }

    if (state.selectedBus != null && !state.showSettingsScreen && !state.showAboutScreen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissBusDetails,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            BusDetailsSheetContent(
                bus = state.selectedBus,
                details = state.busDetails,
                isLoading = state.isLoadingBusDetails,
                error = state.busDetailsError,
                watchedAlarm = state.watchedAlarm,
                onToggleAlarm = { onToggleBusAlarm(state.selectedBus) },
            )
        }
    }
}

@Composable
private fun OriginSetupScreen(
    state: CorridorUiState,
    onOriginQueryChanged: (String) -> Unit,
    onSelectOriginStop: (StopDto) -> Unit,
    onFetchViaGps: () -> Unit,
    onDismissOriginGpsResults: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val isTyping = state.originInputQuery.isNotEmpty()
    val results = if (state.isOriginGpsResultsVisible && !isTyping) {
        state.originGpsStops
    } else {
        state.originSearchResults
    }
    val resultsLabel = if (state.isOriginGpsResultsVisible && !isTyping) {
        "Nearest bus stops (GPS)"
    } else {
        "Matching starting bus stops"
    }

    StopSelectionScreen(
        query = state.originInputQuery,
        placeholder = "Search starting bus stop",
        onQueryChanged = onOriginQueryChanged,
        frequentStops = state.frequentOriginOptions.take(3),
        frequentTitle = "Frequent starting stops",
        emptyFrequentHint = "Your top 3 starting stops will appear here.",
        showGpsResults = state.isOriginGpsResultsVisible && !isTyping,
        isSearching = if (state.isOriginGpsResultsVisible && !isTyping) state.isFetchingGps else state.isOriginSearching,
        resultsTitle = resultsLabel,
        results = results,
        selectedStopId = state.selectedOriginStop?.stopId,
        errorMessage = state.errorMessage,
        onSelectStop = onSelectOriginStop,
        onCollapseExpanded = {
            if (isTyping) {
                onOriginQueryChanged("")
            } else {
                onDismissOriginGpsResults()
            }
        },
        onSubmitKeyboardSearch = null,
        headerContent = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppIconBadge(size = 36.dp)
                    Text(
                        text = "Delhi Bus Live",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings")
                }
            }
        },
        gpsOptionContent = {
            GpsOptionRow(
                isFetching = state.isFetchingGps,
                nearestStop = state.originGpsStops.firstOrNull(),
                onClick = onFetchViaGps,
            )
        },
    )
}

@Composable
private fun DestinationSetupScreen(
    state: CorridorUiState,
    onDestQueryChanged: (String) -> Unit,
    onSelectDestStop: (StopDto) -> Unit,
    onBackToOrigin: () -> Unit,
    onGoToMainScreen: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val reachableIds = remember(state.reachableDestStops) {
        state.reachableDestStops.mapTo(HashSet()) { it.stopId }
    }
    val reachableNames = remember(state.reachableDestStops) {
        state.reachableDestStops.mapTo(HashSet()) { it.name.trim().lowercase() }
    }
    val filteredFrequentDests = remember(state.frequentDestOptions, reachableIds, reachableNames) {
        if (reachableIds.isEmpty()) {
            state.frequentDestOptions.take(3)
        } else {
            state.frequentDestOptions.filter { stop ->
                stop.stopId in reachableIds || stop.name.trim().lowercase() in reachableNames
            }.take(3)
        }
    }

    StopSelectionScreen(
        query = state.destQuery,
        placeholder = "Search destination on this side of road",
        onQueryChanged = onDestQueryChanged,
        frequentStops = filteredFrequentDests,
        frequentTitle = "Frequent destinations",
        emptyFrequentHint = if (state.reachableDestStops.isNotEmpty() && state.frequentDestOptions.isNotEmpty()) {
            "No recent destinations on this side of the road."
        } else {
            "Your top 3 destination stops will appear here."
        },
        showGpsResults = false,
        isSearching = state.isDestSearching,
        resultsTitle = "Stops on this side of the road",
        results = state.destSearchResults,
        selectedStopId = state.selectedDestStop?.stopId,
        errorMessage = state.errorMessage,
        onSelectStop = onSelectDestStop,
        onCollapseExpanded = { onDestQueryChanged("") },
        onSubmitKeyboardSearch = {
            if (state.destQuery.isNotBlank()) {
                onGoToMainScreen()
            }
        },
        idleBottomTitle = "Bus stops on this side of the road (${state.reachableDestStops.size})",
        idleBottomStops = state.reachableDestStops,
        isIdleBottomLoading = state.isLoadingReachableDests,
        emptySearchText = "No stops on this side of the road match your search.",
        headerContent = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    IconButton(onClick = onBackToOrigin) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Column {
                        Text(
                            text = "Destination",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = "From: ${state.selectedOriginStop?.name ?: "Selected stop"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings")
                }
            }
        },
        gpsOptionContent = null,
    )
}

@Composable
private fun StopSelectionScreen(
    query: String,
    placeholder: String,
    onQueryChanged: (String) -> Unit,
    frequentStops: List<StopDto>,
    frequentTitle: String,
    emptyFrequentHint: String,
    showGpsResults: Boolean,
    isSearching: Boolean,
    resultsTitle: String,
    results: List<StopDto>,
    selectedStopId: String?,
    errorMessage: String?,
    onSelectStop: (StopDto) -> Unit,
    onCollapseExpanded: () -> Unit,
    onSubmitKeyboardSearch: (() -> Unit)?,
    headerContent: @Composable () -> Unit,
    gpsOptionContent: (@Composable () -> Unit)?,
    idleBottomTitle: String? = null,
    idleBottomStops: List<StopDto> = emptyList(),
    isIdleBottomLoading: Boolean = false,
    emptySearchText: String? = null,
) {
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val isExpanded = query.isNotEmpty() || showGpsResults
    val groupedIdleBottom = remember(idleBottomStops) { groupOppositeRoadStops(idleBottomStops) }
    val groupedResults = remember(results) { groupOppositeRoadStops(results) }

    BackHandler(enabled = isExpanded) {
        focusManager.clearFocus()
        onCollapseExpanded()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        val maxIdleOptionsHeight = (maxHeight * 0.50f - 128.dp).coerceAtLeast(110.dp)
        val idleTopMaxHeight = if (idleBottomTitle != null) {
            (maxHeight * 0.30f).coerceAtLeast(96.dp)
        } else {
            maxIdleOptionsHeight
        }

        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = !isExpanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                headerContent()
            }

            OutlinedTextField(
                value = query,
                onValueChange = onQueryChanged,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = if (isExpanded) 8.dp else 4.dp),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                placeholder = {
                    Text(
                        text = placeholder,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    if (isExpanded) {
                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                onCollapseExpanded()
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    } else {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    }
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChanged("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(
                    imeAction = if (onSubmitKeyboardSearch != null) ImeAction.Search else ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        focusManager.clearFocus()
                        onSubmitKeyboardSearch?.invoke()
                    },
                    onDone = { focusManager.clearFocus() },
                ),
            )

            if (!isExpanded) {
                // Idle view keeps frequent stops compact at the top; destination screen lists stops on this side below.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = idleTopMaxHeight)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    gpsOptionContent?.invoke()

                    Text(
                        text = frequentTitle,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )

                    if (frequentStops.isEmpty()) {
                        Text(
                            text = emptyFrequentHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            frequentStops.take(3).forEach { stop ->
                                FrequentStopRow(
                                    stop = stop,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        focusManager.clearFocus()
                                        onSelectStop(stop)
                                    },
                                )
                            }
                        }
                    }

                    if (errorMessage != null) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                if (idleBottomTitle == null) {
                    Spacer(modifier = Modifier.weight(1f))
                } else {
                    if (isIdleBottomLoading) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = idleBottomTitle,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    if (idleBottomStops.isEmpty() && !isIdleBottomLoading) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Text(
                                text = "No downstream stops found from this stand.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 16.dp),
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(groupedIdleBottom, key = { "side_${it.key}" }) { group ->
                                StopGroupCard(
                                    group = group,
                                    selectedStopId = selectedStopId,
                                    onSelectStop = { stop ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        focusManager.clearFocus()
                                        onSelectStop(stop)
                                    },
                                )
                            }
                        }
                    }
                }
            } else {
                if (isSearching) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }

                Text(
                    text = resultsTitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )

                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                when {
                    isSearching && results.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                    }
                    results.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Text(
                                text = if (showGpsResults) {
                                    "No nearby bus stops found from GPS."
                                } else {
                                    emptySearchText ?: "No matching bus stops found."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 24.dp),
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(groupedResults, key = { "opt_${it.key}" }) { group ->
                                StopGroupCard(
                                    group = group,
                                    selectedStopId = selectedStopId,
                                    onSelectStop = { stop ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        focusManager.clearFocus()
                                        onSelectStop(stop)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GpsOptionRow(
    isFetching: Boolean,
    nearestStop: StopDto?,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val nearestLabel = nearestStop?.let { stop ->
        val dirArrow = stop.compassDirection()?.let { " ${it.arrow}" }.orEmpty()
        val distM = stop.distanceM ?: stop.distanceFromUserM
        if (distM != null) {
            val distText = if (distM < 1000.0) {
                "${distM.roundToInt()} m"
            } else {
                String.format(Locale.US, "%.1f km", distM / 1000.0)
            }
            "Nearest: ${stop.name}$dirArrow ($distText)"
        } else {
            "Nearest: ${stop.name}$dirArrow"
        }
    }

    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isFetching) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = Icons.Filled.MyLocation,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isFetching) "Finding nearest bus stop..." else "Use GPS to find nearest bus stop",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!isFetching && nearestLabel != null) {
                    Text(
                        text = nearestLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DirectionArrowBadge(direction: CompassDirection) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
    ) {
        Icon(
            imageVector = Icons.Filled.ArrowUpward,
            contentDescription = "Heading ${direction.label}",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(horizontal = 5.dp, vertical = 2.dp)
                .size(14.dp)
                .rotate(direction.iconDegrees),
        )
    }
}

@Composable
private fun StopNameWithDirection(
    stop: StopDto,
    modifier: Modifier = Modifier,
) {
    val dir = stop.compassDirection()
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stop.name,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (dir != null) {
            DirectionArrowBadge(direction = dir)
        }
    }
}

@Composable
private fun FrequentStopRow(
    stop: StopDto,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                StopNameWithDirection(stop = stop)
                if (stop.towardsLabel.isNotBlank()) {
                    Text(
                        text = stop.towardsLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun StopGroupCard(
    group: StopGroup,
    selectedStopId: String?,
    onSelectStop: (StopDto) -> Unit,
) {
    if (group.stops.size <= 1) {
        val stop = group.stops.firstOrNull() ?: return
        StopOptionRow(
            stop = stop,
            selected = selectedStopId == stop.stopId,
            onClick = { onSelectStop(stop) },
        )
        return
    }

    val hasSelected = group.stops.any { it.stopId == selectedStopId }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (hasSelected) DeepTealAccent else MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            group.stops.forEachIndexed { idx, stop ->
                if (idx > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    )
                }
                val isSelected = selectedStopId == stop.stopId
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isSelected) SoftCyan.copy(alpha = 0.45f) else Color.Transparent
                        )
                        .clickable { onSelectStop(stop) },
                ) {
                    StopOptionRowContent(stop = stop)
                }
            }
        }
    }
}

@Composable
private fun StopOptionRow(
    stop: StopDto,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) SoftCyan.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(
            1.dp,
            if (selected) DeepTealAccent else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        StopOptionRowContent(stop = stop)
    }
}

@Composable
private fun StopOptionRowContent(stop: StopDto) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            StopNameWithDirection(stop = stop)
            if (stop.towardsLabel.isNotBlank()) {
                Text(
                    text = stop.towardsLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val distM = stop.distanceM ?: stop.distanceFromUserM
        if (distM != null) {
            Spacer(Modifier.width(8.dp))
            val label = if (distM < 1000.0) {
                "${distM.roundToInt()} m"
            } else {
                String.format(Locale.US, "%.1f km", distM / 1000.0)
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = SkyBlueLight.copy(alpha = 0.35f),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun MainTrackScreen(
    state: CorridorUiState,
    onBackToSetup: () -> Unit,
    onSwitchRoad: (StopDto) -> Unit,
    onRefreshNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onBusClick: (ApproachingBusDto) -> Unit,
    onClearWatchedAlarm: () -> Unit,
    onStartJourney: (List<String>) -> Unit,
) {
    val originDisplay = state.corridors?.origin?.name
        ?: state.selectedOriginStop?.name
        ?: "GPS Stand"
    val destDisplay = state.destQuery.ifBlank { "Destination" }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = onBackToSetup,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            state.isReconnecting -> PinkOrchid
                                            state.lastUpdatedLabel.isNotBlank() -> Celadon
                                            else -> Periwinkle
                                        }
                                    )
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = originDisplay,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = "to",
                                modifier = Modifier
                                    .padding(horizontal = 5.dp)
                                    .size(14.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = destDisplay,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }

                    IconButton(onClick = onRefreshNow, modifier = Modifier.size(38.dp)) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = "Refresh",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.size(38.dp)) {
                        Icon(
                            Icons.Filled.Settings,
                            contentDescription = "Settings",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // Graceful reconnecting banner (keeps existing buses visible)
                if (state.isReconnecting) {
                    Surface(
                        color = PinkOrchid.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Reconnecting… showing last update (${state.lastUpdatedLabel})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = DeepInk,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }

                // Active arrival alarm banner
                state.watchedAlarm?.let { alarm ->
                    Surface(
                        color = SoftCyan.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    Icons.Filled.NotificationsActive,
                                    contentDescription = null,
                                    tint = DeepTealAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (alarm.triggered) {
                                        "Alert sent for ${alarm.routeNumber} (${alarm.vehicleId})"
                                    } else {
                                        "Watching ${alarm.routeNumber} (${alarm.vehicleId}) • alert 1 stop away"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = DeepInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "Dismiss",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = DeepOrchidAccent,
                                modifier = Modifier
                                    .clickable { onClearWatchedAlarm() }
                                    .padding(horizontal = 6.dp),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                state.isLoading -> {
                    CorridorSkeletonCard()
                }
                state.errorMessage != null && state.corridors?.corridors.isNullOrEmpty() -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onBackToSetup) {
                                Text("Change Stops")
                            }
                            Button(onClick = onRefreshNow) {
                                Text("Retry")
                            }
                        }
                    }
                }
                state.corridors != null && state.corridors.corridors.isEmpty() -> {
                    val alternates = state.corridors.alternateOrigins
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "No direct buses from ${state.corridors.origin?.name ?: "this stop"} to ${state.destQuery}.",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (alternates.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { onSwitchRoad(alternates.first()) }) {
                                Text("Switch Road (${alternates.first().name})")
                            }
                        } else {
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(onClick = onBackToSetup) {
                                Text("Change Stops")
                            }
                        }
                    }
                }
                state.corridors != null -> {
                    MultiRoadPagerContent(
                        corridors = state.corridors,
                        watchedVehicleId = state.watchedAlarm?.vehicleId,
                        onSwitchRoad = onSwitchRoad,
                        onBusClick = onBusClick,
                        onStartJourney = onStartJourney,
                    )
                }
            }
        }
    }
}

@Composable
private fun MultiRoadPagerContent(
    corridors: CorridorsResponse,
    watchedVehicleId: String?,
    onSwitchRoad: (StopDto) -> Unit,
    onBusClick: (ApproachingBusDto) -> Unit,
    onStartJourney: (List<String>) -> Unit,
) {
    val roads = corridors.corridors
    val originName = corridors.origin?.name ?: "Your Stop"
    val alternates = corridors.alternateOrigins
    val onSwitchAction = {
        alternates.firstOrNull()?.let { onSwitchRoad(it) }
        Unit
    }

    if (roads.size == 1) {
        Column(modifier = Modifier.fillMaxSize()) {
            VerticalRoadLane(
                corridor = roads.first(),
                originName = originName,
                hasAlternateOrigin = alternates.isNotEmpty(),
                watchedVehicleId = watchedVehicleId,
                onSwitchRoad = onSwitchAction,
                onBusClick = onBusClick,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            StartJourneyFooter(
                onClick = { onStartJourney(roads.first().routeIds) },
            )
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { roads.size })
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(roads, key = { _, road -> road.corridorId }) { idx, road ->
                val selected = pagerState.currentPage == idx
                val etaText = road.soonestEtaMin?.let { if (it == 0) "DUE" else "${it}m" } ?: "--"
                FilterChip(
                    selected = selected,
                    onClick = { scope.launch { pagerState.animateScrollToPage(idx) } },
                    label = {
                        Text(
                            text = "Road ${idx + 1} • $etaText",
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 14.dp),
            pageSpacing = 10.dp,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(bottom = 6.dp),
        ) { page ->
            VerticalRoadLane(
                corridor = roads[page],
                originName = originName,
                hasAlternateOrigin = alternates.isNotEmpty(),
                watchedVehicleId = watchedVehicleId,
                onSwitchRoad = onSwitchAction,
                onBusClick = onBusClick,
            )
        }

        StartJourneyFooter(
            onClick = {
                val activeRoad = roads.getOrNull(pagerState.currentPage) ?: roads.first()
                onStartJourney(activeRoad.routeIds)
            },
        )
    }
}

@Composable
private fun StartJourneyFooter(
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = DeepGreenAccent,
                contentColor = Color.White,
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.DirectionsBus,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Start Journey",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = "tap after getting on bus",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BusDetailsSheetContent(
    bus: ApproachingBusDto,
    details: BusDetailsResponse?,
    isLoading: Boolean,
    error: String?,
    watchedAlarm: WatchedBusAlarm?,
    onToggleAlarm: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val stops = details?.stops.orEmpty()

    val busType = details?.vehicle?.busType?.ifBlank { bus.busType } ?: bus.busType
    val busTypeLabel = details?.vehicle?.busTypeLabel?.ifBlank { bus.busTypeLabel }
        ?: bus.busTypeLabel.ifBlank { "Delhi Bus" }
    val drawableRes = when (busType) {
        "blue_electric" -> R.drawable.bus_blue_electric
        "orange_cluster" -> R.drawable.bus_orange_cluster
        "green_devi" -> R.drawable.bus_green_devi
        else -> R.drawable.bus_green_dtc
    }

    val lastStopFull = details?.lastStopName?.ifBlank { bus.lastStopName }
        ?: bus.lastStopName.ifBlank { bus.headsign }
    val currentNearStop = details?.vehicle?.currentStopName?.ifBlank { bus.nearStop } ?: bus.nearStop
    val etaMin = details?.vehicle?.etaMinutes ?: bus.etaMinutes
    val distKm = details?.vehicle?.distanceToOriginKm ?: bus.distanceKm
    val baseLastPingSec = details?.vehicle?.lastPingSec ?: bus.lastPingSec
    val isAc = details?.vehicle?.isAc ?: bus.isAc
    val fuelType = details?.vehicle?.fuelType?.ifBlank { bus.fuelType } ?: bus.fuelType
    val acLabel = if (isAc) "AC" else "Non-AC"
    val isWatched = watchedAlarm?.vehicleId == bus.vehicleId

    var elapsedSinceLoadSec by remember(bus.vehicleId, details) { mutableIntStateOf(0) }
    LaunchedEffect(bus.vehicleId, details) {
        elapsedSinceLoadSec = 0
        while (true) {
            delay(1000L)
            elapsedSinceLoadSec += 1
        }
    }
    val locationUpdatedText = formatLastUpdatedAgo(baseLastPingSec + elapsedSinceLoadSec)

    // Arrival clock time (e.g. "4:15 PM")
    val arrivalClock = remember(etaMin) {
        val targetMs = System.currentTimeMillis() + (etaMin * 60_000L)
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(targetMs))
    }

    // Stops away between bus current stop and user's origin stand
    val stopsAway = remember(stops) {
        val curIdx = stops.indexOfFirst { it.isCurrentStop }
        val origIdx = stops.indexOfFirst { it.isOriginStop }
        if (curIdx >= 0 && origIdx >= curIdx) origIdx - curIdx else null
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "banner") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(RoundedCornerShape(16.dp)),
            ) {
                Image(
                    painter = painterResource(id = drawableRes),
                    contentDescription = busTypeLabel,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isAc) SkyBlueLight else PinkOrchid,
                    ) {
                        Text(
                            text = acLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = DeepInk,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (fuelType == "Electric") Celadon else Periwinkle,
                    ) {
                        Text(
                            text = fuelType,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = DeepInk,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = DeepInk.copy(alpha = 0.78f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp),
                ) {
                    Text(
                        text = "$busTypeLabel • ${bus.vehicleId}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }

        item(key = "route_header") {
            // Route number + Last Stop in full + Share icon
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = when (busType) {
                        "blue_electric" -> ElectricAqua
                        "green_devi" -> Celadon
                        "orange_cluster" -> PinkOrchid
                        else -> SoftCyan
                    },
                ) {
                    Text(
                        text = bus.routeNumber,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = DeepInk,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Text(
                    text = "Route ${bus.routeNumber} → $lastStopFull",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        val shareText = "Tracking Delhi Bus ${bus.routeNumber} (${bus.vehicleId}) — " +
                            "currently near ${currentNearStop.ifBlank { "en route" }}, " +
                            "reaching my stop in ~$etaMin min ($arrivalClock)."
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Bus ETA"))
                    }
                ) {
                    Icon(Icons.Filled.Share, contentDescription = "Share Bus ETA")
                }
            }
        }

        item(key = "live_info") {
            // Key live info + Arrival Alarm toggle
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    InfoLineRow(
                        icon = Icons.Filled.DirectionsBus,
                        iconTint = MaterialTheme.colorScheme.primary,
                        label = "Currently near: ",
                        value = buildString {
                            append(currentNearStop.ifBlank { "En route" })
                            if (stopsAway != null) append(" ($stopsAway stops away)")
                        },
                    )
                    InfoLineRow(
                        icon = Icons.Filled.AccessTime,
                        iconTint = DeepGreenAccent,
                        label = "Time to reach your stop: ",
                        value = if (etaMin == 0) {
                            "Arriving now ($distKm km)"
                        } else {
                            "~$etaMin min (arrives $arrivalClock • $distKm km)"
                        },
                    )
                    InfoLineRow(
                        icon = Icons.Filled.Update,
                        iconTint = DeepBlueAccent,
                        label = "Location updated: ",
                        value = locationUpdatedText,
                    )
                    InfoLineRow(
                        icon = Icons.Filled.Flag,
                        iconTint = DeepOrchidAccent,
                        label = "Last stop: ",
                        value = lastStopFull,
                    )

                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleAlarm()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isWatched) Celadon else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (isWatched) DeepGreenAccent else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = if (isWatched) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
                                contentDescription = null,
                                tint = if (isWatched) DeepGreenAccent else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isWatched) {
                                    "Alarm active • will notify 1 stop away (Tap to turn off)"
                                } else {
                                    "Notify me when 1 stop away"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isWatched) DeepInk else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        item(key = "full_route_header") {
            Text(
                text = "Full Route (${details?.totalStops ?: "..."} stops)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        when {
            isLoading -> {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
            error != null -> {
                item(key = "error") {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            else -> {
                items(stops, key = { "${it.sequence}_${it.stopId}" }) { stop ->
                    RouteStopTimelineRow(stop = stop)
                }
            }
        }
    }
}

private fun formatLastUpdatedAgo(seconds: Int): String {
    val safeSec = seconds.coerceAtLeast(0)
    return when {
        safeSec <= 5 -> "Just now"
        safeSec < 60 -> "$safeSec sec ago"
        safeSec < 120 -> "1 min ago"
        else -> "${safeSec / 60} min ago"
    }
}

@Composable
private fun InfoLineRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    label: String,
    value: String,
) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RouteStopTimelineRow(stop: RouteStopDetailDto) {
    val dotColor = when {
        stop.isCurrentStop -> PinkOrchid
        stop.isOriginStop -> Celadon
        stop.isDestinationStop -> BabyBlueIce
        stop.isLastStop -> Periwinkle
        stop.state == "passed" -> Color(0xFF94A3B8)
        else -> SkyBlueLight
    }

    val badgeTextColor = when {
        stop.isCurrentStop -> DeepOrchidAccent
        stop.isOriginStop -> DeepGreenAccent
        stop.isDestinationStop -> DeepBlueAccent
        stop.isLastStop -> DeepPurpleAccent
        else -> DeepInk
    }

    val highlightBg = when {
        stop.isCurrentStop -> PinkOrchid.copy(alpha = 0.25f)
        stop.isOriginStop -> Celadon.copy(alpha = 0.28f)
        stop.isDestinationStop -> BabyBlueIce.copy(alpha = 0.25f)
        else -> Color.Transparent
    }

    Surface(
        color = highlightBg,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(if (stop.isCurrentStop || stop.isOriginStop || stop.isDestinationStop) 12.dp else 8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stop.name,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (stop.isCurrentStop || stop.isOriginStop || stop.isDestinationStop || stop.isLastStop) {
                    FontWeight.Bold
                } else {
                    FontWeight.Normal
                },
                color = if (stop.state == "passed" && !stop.isCurrentStop) {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f),
            )

            val badgeText = when {
                stop.isCurrentStop -> "BUS HERE"
                stop.isOriginStop -> "YOUR STAND"
                stop.isDestinationStop -> "GET OFF"
                stop.isLastStop -> "LAST STOP"
                else -> null
            }
            if (badgeText != null) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = dotColor.copy(alpha = 0.7f),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeTextColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 820)
@Composable
private fun SetupScreenPreview() {
    DelhiBusLiveTheme {
        CorridorScreen(
            state = CorridorUiState(
                step = AppStep.ORIGIN_SETUP,
                originGpsStops = listOfNotNull(
                    SampleCorridorData.previewResponse.origin,
                    SampleCorridorData.previewResponse.alternateOrigins.firstOrNull(),
                ),
                frequentOriginOptions = listOfNotNull(
                    SampleCorridorData.previewResponse.origin,
                    SampleCorridorData.previewResponse.alternateOrigins.firstOrNull(),
                ),
                nearbyDestStops = listOfNotNull(
                    SampleCorridorData.previewResponse.origin,
                    SampleCorridorData.previewResponse.alternateOrigins.firstOrNull(),
                ),
            ),
            onOriginQueryChanged = {},
            onSelectOriginStop = {},
            onBackToOrigin = {},
            onFetchViaGps = {},
            onDismissOriginGpsResults = {},
            onDestQueryChanged = {},
            onSelectDestStop = {},
            onGoToMainScreen = {},
            onBackToSetup = {},
            onSwitchRoad = {},
            onRefreshNow = {},
            onOpenSettings = {},
            onCloseSettings = {},
            onOpenAbout = {},
            onCloseAbout = {},
            onSelectThemeMode = {},
            onBusClick = {},
            onDismissBusDetails = {},
            onToggleBusAlarm = {},
            onClearWatchedAlarm = {},
            onClearCellStore = {},
            onStartJourney = {},
            onSelectJourneyRouteOption = {},
            onEndJourney = {},
            onCloseJourneySummary = {},
            onPlanReturnJourney = {},
        )
    }
}

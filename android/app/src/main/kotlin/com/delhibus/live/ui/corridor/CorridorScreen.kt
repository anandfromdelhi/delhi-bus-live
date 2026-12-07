package com.delhibus.live.ui.corridor

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Update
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delhibus.live.R
import com.delhibus.live.location.LocationHelper
import com.delhibus.live.model.ApproachingBusDto
import com.delhibus.live.model.BusDetailsResponse
import com.delhibus.live.model.CorridorsResponse
import com.delhibus.live.model.JourneyAlertMode
import com.delhibus.live.model.JourneyRouteOptionDto
import com.delhibus.live.model.LiveTrackViewMode
import com.delhibus.live.model.RouteStopDetailDto
import com.delhibus.live.model.SampleCorridorData
import com.delhibus.live.model.SavedTripPair
import com.delhibus.live.model.StopDto
import com.delhibus.live.model.WatchedBusAlarm
import com.delhibus.live.ui.journey.JourneyEndScreen
import com.delhibus.live.ui.journey.JourneyTrackScreen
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

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        val fromTap = pendingGpsUserTap
        pendingGpsUserTap = false
        viewModel.onLocationPermissionResult(ok)
        if (ok && fromTap) {
            viewModel.fetchViaGps(autoSelectIfEmpty = false, showResults = true)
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

    if (!state.showSettingsScreen && !state.showAboutScreen) {
        when (state.step) {
            AppStep.ROUTE_SETUP -> Unit
            AppStep.MAIN_TRACK -> BackHandler { viewModel.backToOriginStep() }
            AppStep.JOURNEY_TRACK -> Unit
            AppStep.JOURNEY_END -> Unit
        }
    }

    CorridorScreen(
        state = state,
        onOriginQueryChanged = viewModel::onOriginQueryChanged,
        onSelectOriginStop = { stop -> viewModel.selectOriginStop(stop, advanceToDestination = false) },
        onSetActiveSetupField = viewModel::setActiveSetupField,
        onSwapOriginAndDestination = viewModel::swapOriginAndDestination,
        onLaunchTripPair = viewModel::launchTripPair,
        onTogglePinTrip = viewModel::togglePinTrip,
        onRetryConnection = viewModel::retryServerConnection,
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
        onAddExtraDestination = viewModel::addExtraDestination,
        onRemoveExtraDestination = viewModel::removeExtraDestination,
        onGoToMainScreen = viewModel::openMainScreen,
        onBackToSetup = viewModel::backToOriginStep,
        onRefreshNow = viewModel::refreshNow,
        onOpenSettings = { viewModel.setShowSettingsScreen(true) },
        onCloseSettings = { viewModel.setShowSettingsScreen(false) },
        onOpenAbout = { viewModel.setShowAboutScreen(true) },
        onCloseAbout = { viewModel.setShowAboutScreen(false) },
        onSelectThemeMode = viewModel::updateThemeMode,
        onSelectJourneyAlertMode = viewModel::updateJourneyAlertMode,
        onToggleExpectedBusLocation = viewModel::updateUseExpectedBusLocation,
        onSelectDefaultTrackViewMode = viewModel::updateDefaultTrackViewMode,
        onSelectTrackViewMode = viewModel::setActiveTrackViewMode,
        onBusClick = viewModel::onBusClicked,
        onDismissBusDetails = viewModel::onDismissBusDetails,
        onToggleBusAlarm = { bus ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            viewModel.toggleBusAlarm(bus)
        },
        onClearWatchedAlarm = viewModel::clearWatchedAlarm,
        onStartJourney = { routeIds, targetStop ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            viewModel.startJourney(routeIds, targetStop)
        },
        onSelectJourneyRouteOption = viewModel::selectJourneyRouteOption,
        onToggleDestPreAlert = { enabled ->
            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            viewModel.setDestPreAlertEnabled(enabled)
        },
        onToggleCustomStopAlert = { stopIndex ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            viewModel.toggleCustomJourneyStopAlert(stopIndex)
        },
        onBackFromJourney = viewModel::returnToUpcomingBusesFromJourney,
        onResumeJourney = viewModel::resumeActiveJourney,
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
    onSetActiveSetupField: (SetupField?, Int) -> Unit,
    onSwapOriginAndDestination: () -> Unit,
    onLaunchTripPair: (SavedTripPair) -> Unit,
    onTogglePinTrip: (SavedTripPair) -> Unit,
    onRetryConnection: () -> Unit,
    onFetchViaGps: () -> Unit,
    onDismissOriginGpsResults: () -> Unit,
    onDestQueryChanged: (String, Int) -> Unit,
    onSelectDestStop: (StopDto, Int) -> Unit,
    onAddExtraDestination: () -> Unit,
    onRemoveExtraDestination: (Int) -> Unit,
    onGoToMainScreen: () -> Unit,
    onBackToSetup: () -> Unit,
    onRefreshNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onCloseAbout: () -> Unit,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onSelectJourneyAlertMode: (JourneyAlertMode) -> Unit,
    onToggleExpectedBusLocation: (Boolean) -> Unit,
    onSelectDefaultTrackViewMode: (LiveTrackViewMode) -> Unit,
    onSelectTrackViewMode: (LiveTrackViewMode) -> Unit,
    onBusClick: (ApproachingBusDto) -> Unit,
    onDismissBusDetails: () -> Unit,
    onToggleBusAlarm: (ApproachingBusDto) -> Unit,
    onClearWatchedAlarm: () -> Unit,
    onStartJourney: (List<String>, StopDto?) -> Unit,
    onSelectJourneyRouteOption: (JourneyRouteOptionDto) -> Unit,
    onToggleDestPreAlert: (Boolean) -> Unit,
    onToggleCustomStopAlert: (Int) -> Unit,
    onBackFromJourney: () -> Unit,
    onResumeJourney: () -> Unit,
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
                journeyAlertMode = state.journeyAlertMode,
                useExpectedBusLocation = state.useExpectedBusLocation,
                defaultTrackViewMode = state.defaultTrackViewMode,
                onSelectThemeMode = onSelectThemeMode,
                onSelectJourneyAlertMode = onSelectJourneyAlertMode,
                onToggleExpectedBusLocation = onToggleExpectedBusLocation,
                onSelectDefaultTrackViewMode = onSelectDefaultTrackViewMode,
                onOpenAbout = onOpenAbout,
                onBack = onCloseSettings,
            )
        }
        state.isServerUnavailable &&
            !(state.step == AppStep.MAIN_TRACK && state.corridors != null) &&
            !(state.step == AppStep.JOURNEY_TRACK && state.activeJourneySession != null) -> {
            ServerDisconnectedScreen(
                isChecking = state.isCheckingConnection,
                showBack = state.step != AppStep.ROUTE_SETUP,
                onRetry = onRetryConnection,
                onBack = onBackToSetup,
                onOpenSettings = onOpenSettings,
            )
        }
        state.step == AppStep.ROUTE_SETUP -> {
            RouteSetupScreen(
                state = state,
                onOriginQueryChanged = onOriginQueryChanged,
                onSelectOriginStop = onSelectOriginStop,
                onDestQueryChanged = onDestQueryChanged,
                onSelectDestStop = onSelectDestStop,
                onAddExtraDestination = onAddExtraDestination,
                onRemoveExtraDestination = onRemoveExtraDestination,
                onSetActiveSetupField = onSetActiveSetupField,
                onSwapOriginAndDestination = onSwapOriginAndDestination,
                onFetchViaGps = onFetchViaGps,
                onDismissOriginGpsResults = onDismissOriginGpsResults,
                onGoToMainScreen = onGoToMainScreen,
                onLaunchTripPair = onLaunchTripPair,
                onTogglePinTrip = onTogglePinTrip,
                onOpenSettings = onOpenSettings,
            )
        }
        state.step == AppStep.MAIN_TRACK -> {
            MainTrackScreen(
                state = state,
                onBackToSetup = onBackToSetup,
                onRefreshNow = onRefreshNow,
                onOpenSettings = onOpenSettings,
                onSelectTrackViewMode = onSelectTrackViewMode,
                onBusClick = onBusClick,
                onClearWatchedAlarm = onClearWatchedAlarm,
                onStartJourney = onStartJourney,
                onResumeJourney = onResumeJourney,
            )
        }
        state.step == AppStep.JOURNEY_TRACK -> {
            JourneyTrackScreen(
                routeOptions = state.journeyRouteOptions,
                selectedRouteId = state.selectedJourneyRouteId,
                isLoading = state.isLoadingJourneyRoute,
                error = state.journeyError,
                session = state.activeJourneySession,
                destPreAlertEnabled = state.destPreAlertEnabled,
                defaultTrackViewMode = state.defaultTrackViewMode,
                onSelectRouteOption = onSelectJourneyRouteOption,
                onToggleDestPreAlert = onToggleDestPreAlert,
                onToggleCustomStopAlert = onToggleCustomStopAlert,
                onBackToTracker = onBackFromJourney,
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
        val busOriginName = state.corridors?.origin?.name
            ?: state.selectedOriginStop?.name.orEmpty()
        val busDestName = state.routeIdToDestinations[state.selectedBus.routeId]
            ?.firstOrNull()?.query
            ?: state.selectedBus.destinationStopName.ifBlank { state.destQuery }
        ModalBottomSheet(
            onDismissRequest = onDismissBusDetails,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            BusDetailsSheetContent(
                bus = state.selectedBus,
                details = state.busDetails,
                originName = busOriginName,
                destName = busDestName,
                isLoading = state.isLoadingBusDetails,
                error = state.busDetailsError,
                watchedAlarm = state.watchedAlarm,
                useExpectedBusLocation = state.useExpectedBusLocation,
                onToggleAlarm = { onToggleBusAlarm(state.selectedBus) },
            )
        }
    }
}

@Composable
private fun ServerDisconnectedScreen(
    isChecking: Boolean,
    showBack: Boolean,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        topBar = {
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
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                modifier = Modifier.size(84.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Server Not Connected",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Unable to reach the bus service right now. Check your internet connection or mobile data and try again.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onRetry,
                enabled = !isChecking,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Connecting...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Retry Connection", fontWeight = FontWeight.Bold)
                }
            }
            if (showBack) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onBack,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                ) {
                    Text("Back to Route Selection")
                }
            }
        }
    }
}

@Composable
private fun RouteSetupScreen(
    state: CorridorUiState,
    onOriginQueryChanged: (String) -> Unit,
    onSelectOriginStop: (StopDto) -> Unit,
    onDestQueryChanged: (String, Int) -> Unit,
    onSelectDestStop: (StopDto, Int) -> Unit,
    onAddExtraDestination: () -> Unit,
    onRemoveExtraDestination: (Int) -> Unit,
    onSetActiveSetupField: (SetupField?, Int) -> Unit,
    onSwapOriginAndDestination: () -> Unit,
    onFetchViaGps: () -> Unit,
    onDismissOriginGpsResults: () -> Unit,
    onGoToMainScreen: () -> Unit,
    onLaunchTripPair: (SavedTripPair) -> Unit,
    onTogglePinTrip: (SavedTripPair) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val activeField = state.activeSetupField
    val isExpanded = activeField != null

    BackHandler(enabled = isExpanded) {
        focusManager.clearFocus()
        if (activeField == SetupField.GPS_NEARBY) {
            onDismissOriginGpsResults()
        } else {
            onSetActiveSetupField(null, 0)
        }
    }

    val hasAnyDest = state.destQuery.isNotBlank() || state.extraDestinations.any { it.query.isNotBlank() }
    val canSearchBuses = hasAnyDest &&
        (state.selectedOriginStop != null || state.gpsFix != null)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        AnimatedVisibility(
            visible = !isExpanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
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
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Start stop input + GPS quick button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = state.originInputQuery,
                        onValueChange = onOriginQueryChanged,
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    onSetActiveSetupField(SetupField.START, 0)
                                }
                            },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        placeholder = {
                            Text(
                                text = "Current bus stop",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            if (activeField == SetupField.START || activeField == SetupField.GPS_NEARBY) {
                                IconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onSetActiveSetupField(null, 0)
                                    },
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Done")
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.DirectionsBus,
                                    contentDescription = null,
                                    tint = DeepGreenAccent,
                                )
                            }
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (state.originInputQuery.isNotEmpty()) {
                                    IconButton(onClick = { onOriginQueryChanged("") }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear start")
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onFetchViaGps()
                                    },
                                ) {
                                    if (state.isFetchingGps) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.MyLocation,
                                            contentDescription = "Nearest stop via GPS",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    )
                }

                // Swap button + destination input
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = state.destQuery,
                        onValueChange = { onDestQueryChanged(it, 0) },
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    onSetActiveSetupField(SetupField.DESTINATION, 0)
                                }
                            },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        placeholder = {
                            Text(
                                text = "Destination bus stop",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            if (activeField == SetupField.DESTINATION && state.activeDestIndex == 0) {
                                IconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onSetActiveSetupField(null, 0)
                                    },
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Done")
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Flag,
                                    contentDescription = null,
                                    tint = DeepOrchidAccent,
                                )
                            }
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (state.destQuery.isNotEmpty()) {
                                    IconButton(onClick = { onDestQueryChanged("", 0) }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear destination")
                                    }
                                }
                                if (state.originInputQuery.isNotBlank() || state.destQuery.isNotBlank()) {
                                    IconButton(onClick = onSwapOriginAndDestination) {
                                        Icon(
                                            imageVector = Icons.Filled.SwapVert,
                                            contentDescription = "Swap start and destination",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                if (canSearchBuses) onGoToMainScreen()
                            },
                        ),
                    )
                }

                // Extra destination inputs (shown only after user taps "+ Add multiple destinations")
                state.extraDestinations.forEachIndexed { extraIdx, extra ->
                    val destIdx = extraIdx + 1
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = extra.query,
                            onValueChange = { onDestQueryChanged(it, destIdx) },
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        onSetActiveSetupField(SetupField.DESTINATION, destIdx)
                                    }
                                },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            placeholder = {
                                Text(
                                    text = "Destination ${destIdx + 1}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = {
                                if (activeField == SetupField.DESTINATION && state.activeDestIndex == destIdx) {
                                    IconButton(
                                        onClick = {
                                            focusManager.clearFocus()
                                            onSetActiveSetupField(null, 0)
                                        },
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Done")
                                    }
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Flag,
                                        contentDescription = null,
                                        tint = DeepTealAccent,
                                    )
                                }
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onRemoveExtraDestination(extraIdx)
                                    },
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Remove destination")
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    focusManager.clearFocus()
                                    if (canSearchBuses) onGoToMainScreen()
                                },
                            ),
                        )
                    }
                }

                if (!isExpanded && state.extraDestinations.size < 4) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                focusManager.clearFocus()
                                onAddExtraDestination()
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            modifier = Modifier.size(20.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = "Add multiple destinations",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Text(
                            text = "Add multiple destinations",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                if (!isExpanded) {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            focusManager.clearFocus()
                            onGoToMainScreen()
                        },
                        enabled = canSearchBuses,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DeepGreenAccent,
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Show Approaching Buses",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        if (state.errorMessage != null) {
            Text(
                text = state.errorMessage,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        when (activeField) {
            SetupField.START,
            SetupField.GPS_NEARBY -> {
                val showGps = activeField == SetupField.GPS_NEARBY ||
                    (state.originInputQuery.isBlank() && state.originGpsStops.isNotEmpty())
                val listToShow = if (showGps && state.originInputQuery.isBlank()) {
                    state.originGpsStops
                } else {
                    state.originSearchResults
                }
                val isLoading = if (showGps && state.originInputQuery.isBlank()) {
                    state.isFetchingGps
                } else {
                    state.isOriginSearching
                }
                val title = if (showGps && state.originInputQuery.isBlank()) {
                    "Nearest starting bus stops (GPS)"
                } else {
                    "Matching starting stops"
                }
                val grouped = remember(listToShow) { groupOppositeRoadStops(listToShow) }

                if (isLoading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        focusManager.clearFocus()
                        onSetActiveSetupField(null, 0)
                    }) {
                        Text("Done")
                    }
                }
                if (listToShow.isEmpty() && !isLoading) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Text(
                            text = if (state.originInputQuery.isBlank()) {
                                "Type a stop name or tap the GPS icon to find nearby stands."
                            } else {
                                "No matching starting bus stops found."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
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
                        items(grouped, key = { "start_${it.key}" }) { group ->
                            StopGroupCard(
                                group = group,
                                selectedStopId = state.selectedOriginStop?.stopId,
                                onSelectStop = { stop ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    focusManager.clearFocus()
                                    onSelectOriginStop(stop)
                                },
                            )
                        }
                    }
                }
            }

            SetupField.DESTINATION -> {
                val activeDestIdx = state.activeDestIndex
                val activeDestQuery = if (activeDestIdx == 0) {
                    state.destQuery
                } else {
                    state.extraDestinations.getOrNull(activeDestIdx - 1)?.query.orEmpty()
                }
                val activeSelectedDestId = if (activeDestIdx == 0) {
                    state.selectedDestStop?.stopId
                } else {
                    state.extraDestinations.getOrNull(activeDestIdx - 1)?.selectedStop?.stopId
                }
                val showReachable = activeDestQuery.isBlank() && state.selectedOriginStop != null
                val listToShow = if (showReachable) state.reachableDestStops else state.destSearchResults
                val isLoading = if (showReachable) state.isLoadingReachableDests else state.isDestSearching
                val title = if (showReachable) {
                    "Bus stops on this side of the road (${listToShow.size})"
                } else {
                    "Matching destination stops"
                }
                val grouped = remember(listToShow) { groupOppositeRoadStops(listToShow) }

                if (isLoading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        focusManager.clearFocus()
                        onSetActiveSetupField(null, 0)
                    }) {
                        Text("Done")
                    }
                }
                if (listToShow.isEmpty() && !isLoading) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Text(
                            text = if (activeDestQuery.isBlank()) {
                                if (state.selectedOriginStop != null) {
                                    "No downstream stops found on this side of the road."
                                } else {
                                    "Type your destination stop name above."
                                }
                            } else {
                                "No matching destination stops found."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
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
                        items(grouped, key = { "dest_${activeDestIdx}_${it.key}" }) { group ->
                            StopGroupCard(
                                group = group,
                                selectedStopId = activeSelectedDestId,
                                onSelectStop = { stop ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    focusManager.clearFocus()
                                    onSelectDestStop(stop, activeDestIdx)
                                },
                            )
                        }
                    }
                }
            }

            null -> {
                val frequentRoutes = remember(state.reverseLastTrip, state.quickTrips) {
                    buildList {
                        state.reverseLastTrip?.let { rev ->
                            val dup = state.quickTrips.any {
                                it.origin.name.equals(rev.origin.name, ignoreCase = true) &&
                                    it.dest.name.equals(rev.dest.name, ignoreCase = true)
                            }
                            if (!dup) add(rev to true)
                        }
                        state.quickTrips.forEach { add(it to false) }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "freq_routes_header") {
                        Text(
                            text = "Frequent Routes",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }

                    if (frequentRoutes.isEmpty()) {
                        item(key = "freq_empty") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Your frequent Start → Destination routes will appear here for one-tap tracking.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    } else {
                        items(
                            frequentRoutes,
                            key = { (pair, isRev) -> "${if (isRev) "rev" else "trip"}_${pair.origin.name}_${pair.dest.name}" },
                        ) { (pair, isReturnSuggestion) ->
                            FrequentRouteCard(
                                pair = pair,
                                isReturnSuggestion = isReturnSuggestion,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    focusManager.clearFocus()
                                    onLaunchTripPair(pair)
                                },
                                onTogglePin = if (isReturnSuggestion) null else {
                                    { onTogglePinTrip(pair) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FrequentRouteCard(
    pair: SavedTripPair,
    isReturnSuggestion: Boolean,
    onClick: () -> Unit,
    onTogglePin: (() -> Unit)?,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (pair.pinned) DeepGreenAccent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (isReturnSuggestion) Icons.Filled.SwapVert else Icons.Filled.History,
                contentDescription = null,
                tint = if (isReturnSuggestion) DeepTealAccent else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = pair.origin.name,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "to",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = if (pair.extraDests.isEmpty()) {
                            pair.dest.name
                        } else {
                            "${pair.dest.name} +${pair.extraDests.size}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                val subtitle = buildString {
                    if (pair.extraDests.isNotEmpty()) {
                        append("Also: ${pair.extraDests.joinToString(", ") { it.name }} • ")
                    }
                    append(
                        when {
                            isReturnSuggestion -> "Suggested return trip"
                            pair.count > 1 -> "Taken ${pair.count} times"
                            else -> "Recent trip"
                        }
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onTogglePin != null) {
                IconButton(
                    onClick = onTogglePin,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = if (pair.pinned) "Unpin route" else "Pin route",
                        tint = if (pair.pinned) DeepGreenAccent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.size(16.dp),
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
    onRefreshNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectTrackViewMode: (LiveTrackViewMode) -> Unit,
    onBusClick: (ApproachingBusDto) -> Unit,
    onClearWatchedAlarm: () -> Unit,
    onStartJourney: (List<String>, StopDto?) -> Unit,
    onResumeJourney: () -> Unit,
) {
    val originDisplay = state.corridors?.origin?.name
        ?: state.selectedOriginStop?.name
        ?: "GPS Stand"
    val allDestNames = buildList {
        if (state.destQuery.isNotBlank()) add(state.destQuery.trim())
        state.extraDestinations.forEach { if (it.query.isNotBlank()) add(it.query.trim()) }
    }.distinctBy { it.lowercase() }
    val isMultiDestination = allDestNames.size > 1
    val destDisplay = state.corridors?.destinationQuery?.ifBlank { null }
        ?: allDestNames.joinToString(", ").ifBlank { "Destination" }
    var mapTicketDialogInfo by remember { mutableStateOf<TicketTripInfo?>(null) }

    mapTicketDialogInfo?.let { info ->
        WhatsAppTicketHelperDialog(
            tripInfo = info,
            onDismiss = { mapTicketDialogInfo = null },
        )
    }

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

                // View mode switcher: Road View vs Delhi Map View
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TrackViewModePill(
                        label = "Road View",
                        icon = Icons.Filled.Route,
                        selected = state.activeTrackViewMode == LiveTrackViewMode.ROAD,
                        onClick = { onSelectTrackViewMode(LiveTrackViewMode.ROAD) },
                        modifier = Modifier.weight(1f),
                    )
                    TrackViewModePill(
                        label = "Delhi Map",
                        icon = Icons.Filled.Map,
                        selected = state.activeTrackViewMode == LiveTrackViewMode.MAP,
                        onClick = { onSelectTrackViewMode(LiveTrackViewMode.MAP) },
                        modifier = Modifier.weight(1f),
                    )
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
                                        "Watching ${alarm.routeNumber} (${alarm.vehicleId}) • alerts 1 stop earlier (locked OK)"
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

                // Active background journey banner (allows returning to live journey after pressing Back)
                state.activeJourneySession?.let { activeSession ->
                    Surface(
                        onClick = onResumeJourney,
                        color = Celadon.copy(alpha = 0.72f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    Icons.Filled.DirectionsBus,
                                    contentDescription = null,
                                    tint = DeepGreenAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Live Journey (${activeSession.route.routeNumber} → ${activeSession.destinationName})",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = DeepInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "Open",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = DeepGreenAccent,
                                modifier = Modifier.padding(start = 8.dp),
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
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "No direct buses from ${state.corridors.origin?.name ?: "this stop"} to $destDisplay.",
                            style = MaterialTheme.typography.titleSmall,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = onBackToSetup) {
                            Text("Change Stops")
                        }
                    }
                }
                state.corridors != null -> {
                    if (state.activeTrackViewMode == LiveTrackViewMode.MAP) {
                        DelhiMapTrackView(
                            corridors = state.corridors,
                            destDisplay = destDisplay,
                            watchedVehicleId = state.watchedAlarm?.vehicleId,
                            useExpectedBusLocation = state.useExpectedBusLocation,
                            lastPollWallMs = state.lastPollWallMs,
                            onBusClick = onBusClick,
                            onStartJourneyClick = {
                                val allRouteIds = state.corridors.corridors
                                    .flatMap { it.routeIds }
                                    .distinct()
                                onStartJourney(allRouteIds, null)
                            },
                            onBuyTicketClick = {
                                val singleRoute = state.corridors.corridors
                                    .flatMap { it.routeNumbers }
                                    .distinct()
                                    .singleOrNull()
                                mapTicketDialogInfo = TicketTripInfo(
                                    routeNumber = singleRoute,
                                    originName = originDisplay,
                                    destinationName = destDisplay,
                                )
                            },
                        )
                    } else {
                        MultiRoadPagerContent(
                            corridors = state.corridors,
                            corridorDestinationLabels = state.corridorDestinationLabels,
                            isMultiDestination = isMultiDestination,
                            watchedVehicleId = state.watchedAlarm?.vehicleId,
                            useExpectedBusLocation = state.useExpectedBusLocation,
                            lastPollWallMs = state.lastPollWallMs,
                            onBusClick = onBusClick,
                            onStartJourney = onStartJourney,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiRoadPagerContent(
    corridors: CorridorsResponse,
    corridorDestinationLabels: Map<String, List<String>>,
    isMultiDestination: Boolean,
    watchedVehicleId: String?,
    useExpectedBusLocation: Boolean,
    lastPollWallMs: Long,
    onBusClick: (ApproachingBusDto) -> Unit,
    onStartJourney: (List<String>, StopDto?) -> Unit,
) {
    val roads = corridors.corridors
    val originName = corridors.origin?.name ?: "Your Stop"
    var ticketDialogInfo by remember { mutableStateOf<TicketTripInfo?>(null) }

    ticketDialogInfo?.let { info ->
        WhatsAppTicketHelperDialog(
            tripInfo = info,
            onDismiss = { ticketDialogInfo = null },
        )
    }

    fun buildRoadTicketInfo(road: com.delhibus.live.model.RoadCorridorDto): TicketTripInfo {
        val destLabel = (if (isMultiDestination) {
            corridorDestinationLabels[road.corridorId]?.joinToString(", ")
        } else {
            corridors.destinationQuery
        }).orEmpty().ifBlank {
            road.approachingBuses.firstOrNull()?.destinationStopName.orEmpty()
        }
        return TicketTripInfo(
            routeNumber = road.routeNumbers.singleOrNull(),
            originName = originName,
            destinationName = destLabel,
        )
    }

    if (roads.size == 1) {
        val road = roads.first()
        val servedDests = if (isMultiDestination) {
            corridorDestinationLabels[road.corridorId].orEmpty()
        } else {
            emptyList()
        }
        Column(modifier = Modifier.fillMaxSize()) {
            VerticalRoadLane(
                corridor = road,
                originName = originName,
                watchedVehicleId = watchedVehicleId,
                useExpectedBusLocation = useExpectedBusLocation,
                lastPollWallMs = lastPollWallMs,
                servedDestinations = servedDests,
                onBusClick = onBusClick,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            StartJourneyFooter(
                onStartJourneyClick = {
                    onStartJourney(road.routeIds, null)
                },
                onBuyTicketClick = {
                    ticketDialogInfo = buildRoadTicketInfo(road)
                },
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
                val chipEta = road.approachingBuses
                    .minOfOrNull { resolveEffectiveBusView(it, useExpectedBusLocation).etaMinutes }
                    ?: road.soonestEtaMin
                val etaText = chipEta?.let { if (it == 0) "DUE" else "${it}m" } ?: "--"
                val prefix = "Road ${idx + 1}"
                FilterChip(
                    selected = selected,
                    onClick = { scope.launch { pagerState.animateScrollToPage(idx) } },
                    label = {
                        Text(
                            text = "$prefix • $etaText",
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
            val road = roads[page]
            val servedDests = if (isMultiDestination) {
                corridorDestinationLabels[road.corridorId].orEmpty()
            } else {
                emptyList()
            }
            VerticalRoadLane(
                corridor = road,
                originName = originName,
                watchedVehicleId = watchedVehicleId,
                useExpectedBusLocation = useExpectedBusLocation,
                lastPollWallMs = lastPollWallMs,
                servedDestinations = servedDests,
                onBusClick = onBusClick,
            )
        }

        StartJourneyFooter(
            onStartJourneyClick = {
                val activeRoad = roads.getOrNull(pagerState.currentPage) ?: roads.first()
                onStartJourney(activeRoad.routeIds, null)
            },
            onBuyTicketClick = {
                val activeRoad = roads.getOrNull(pagerState.currentPage) ?: roads.first()
                ticketDialogInfo = buildRoadTicketInfo(activeRoad)
            },
        )
    }
}

@Composable
internal fun TrackViewModePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun StartJourneyFooter(
    onStartJourneyClick: () -> Unit,
    onBuyTicketClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onStartJourneyClick()
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = DeepGreenAccent,
                contentColor = Color.White,
            ),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            modifier = Modifier
                .weight(1f)
                .height(58.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.DirectionsBus,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Start Journey",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                Text(
                    text = "tap after getting on bus",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.88f),
                )
            }
        }

        OutlinedButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onBuyTicketClick()
            },
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, DeepGreenAccent.copy(alpha = 0.65f)),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            modifier = Modifier.height(58.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ConfirmationNumber,
                        contentDescription = null,
                        tint = DeepGreenAccent,
                        modifier = Modifier.size(17.dp),
                    )
                    Text(
                        text = "Ticket",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = DeepGreenAccent,
                    )
                }
                Text(
                    text = "WhatsApp",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BusDetailsSheetContent(
    bus: ApproachingBusDto,
    details: BusDetailsResponse?,
    originName: String,
    destName: String,
    isLoading: Boolean,
    error: String?,
    watchedAlarm: WatchedBusAlarm?,
    useExpectedBusLocation: Boolean,
    onToggleAlarm: () -> Unit,
) {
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
    val baseLastPingSec = details?.vehicle?.lastPingSec ?: bus.lastPingSec
    val isAc = details?.vehicle?.isAc ?: bus.isAc
    val fuelType = details?.vehicle?.fuelType?.ifBlank { bus.fuelType } ?: bus.fuelType
    val acLabel = if (isAc) "AC" else "Non-AC"
    val isWatched = watchedAlarm?.vehicleId == bus.vehicleId
    var showWhatsAppTicketDialog by remember { mutableStateOf(false) }

    if (showWhatsAppTicketDialog) {
        WhatsAppTicketHelperDialog(
            tripInfo = TicketTripInfo(
                routeNumber = bus.routeNumber,
                isAc = isAc,
                originName = originName,
                destinationName = destName,
            ),
            onDismiss = { showWhatsAppTicketDialog = false },
        )
    }

    var elapsedSinceLoadSec by remember(bus.vehicleId, details) { mutableIntStateOf(0) }
    LaunchedEffect(bus.vehicleId, details) {
        elapsedSinceLoadSec = 0
        while (true) {
            delay(1000L)
            elapsedSinceLoadSec += 1
        }
    }

    val effBusView = remember(bus, details, useExpectedBusLocation, elapsedSinceLoadSec) {
        val baseForCalc = if (details?.vehicle != null) {
            bus.copy(
                distanceKm = details.vehicle.distanceToOriginKm ?: bus.distanceKm,
                etaMinutes = details.vehicle.etaMinutes ?: bus.etaMinutes,
                nearStop = details.vehicle.currentStopName.ifBlank { bus.nearStop },
                lastPingSec = details.vehicle.lastPingSec,
                avgSpeedMps = details.vehicle.avgSpeedMps,
                expectedDistanceKm = details.vehicle.expectedDistanceToOriginKm ?: bus.expectedDistanceKm,
                expectedEtaMinutes = details.vehicle.expectedEtaMinutes ?: bus.expectedEtaMinutes,
                expectedNearStop = details.vehicle.expectedCurrentStopName.ifBlank { bus.expectedNearStop },
            )
        } else {
            bus
        }
        resolveEffectiveBusView(
            bus = baseForCalc,
            useExpectedLocation = useExpectedBusLocation,
            extraElapsedSec = elapsedSinceLoadSec,
        )
    }

    val currentNearStop = effBusView.nearStop
    val etaMin = effBusView.etaMinutes
    val distKm = effBusView.distanceKm
    val locationUpdatedText = formatLastUpdatedAgo(baseLastPingSec + elapsedSinceLoadSec)

    // Arrival clock time (e.g. "4:15 PM")
    val arrivalClock = remember(etaMin) {
        val targetMs = System.currentTimeMillis() + (etaMin * 60_000L)
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(targetMs))
    }

    val effectiveCurrentSeq = if (useExpectedBusLocation) {
        details?.vehicle?.expectedCurrentStopSequence ?: details?.vehicle?.currentStopSequence
    } else {
        details?.vehicle?.currentStopSequence
    }

    val busHereIndex = remember(stops, effectiveCurrentSeq) {
        if (effectiveCurrentSeq != null) {
            stops.indexOfFirst { it.sequence == effectiveCurrentSeq }
        } else {
            stops.indexOfFirst { it.isCurrentStop }
        }
    }

    // Stops away between bus current stop and user's origin stand
    val stopsAway = remember(stops, busHereIndex) {
        val origIdx = stops.indexOfFirst { it.isOriginStop }
        if (busHereIndex >= 0 && origIdx >= busHereIndex) origIdx - busHereIndex else null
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
            // Route number + Last Stop in full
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
                        label = if (useExpectedBusLocation) "Expected near: " else "Last seen near: ",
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
                                    "Alarm active • alerts 1 stop earlier (even locked)"
                                } else {
                                    "Alert me 1 stop before my stop (works if locked)"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isWatched) DeepInk else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showWhatsAppTicketDialog = true
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = SoftCyan.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, DeepGreenAccent.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ConfirmationNumber,
                                contentDescription = null,
                                tint = DeepGreenAccent,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Buy Ticket on WhatsApp",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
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
                item(key = "full_route_list") {
                    val routeListState = rememberLazyListState()
                    var hasAutoScrolled by remember(bus.vehicleId, details?.routeId) { mutableStateOf(false) }

                    LaunchedEffect(stops.size, busHereIndex, hasAutoScrolled) {
                        if (!hasAutoScrolled && stops.isNotEmpty()) {
                            val targetIdx = when {
                                busHereIndex >= 0 -> (busHereIndex - 1).coerceAtLeast(0)
                                else -> {
                                    val origIdx = stops.indexOfFirst { it.isOriginStop }
                                    if (origIdx >= 0) (origIdx - 1).coerceAtLeast(0) else 0
                                }
                            }
                            routeListState.scrollToItem(targetIdx)
                            hasAutoScrolled = true
                        }
                    }

                    LazyColumn(
                        state = routeListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(stops, key = { "${it.sequence}_${it.stopId}" }) { stop ->
                            val isCurrentForDisplay = if (effectiveCurrentSeq != null) {
                                stop.sequence == effectiveCurrentSeq
                            } else {
                                stop.isCurrentStop
                            }
                            val displayState = if (effectiveCurrentSeq != null) {
                                when {
                                    stop.sequence < effectiveCurrentSeq -> "passed"
                                    stop.sequence == effectiveCurrentSeq -> "current"
                                    else -> "upcoming"
                                }
                            } else {
                                stop.state
                            }
                            RouteStopTimelineRow(
                                stop = stop.copy(
                                    isCurrentStop = isCurrentForDisplay,
                                    state = displayState,
                                )
                            )
                        }
                    }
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
                step = AppStep.ROUTE_SETUP,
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
            onSetActiveSetupField = { _, _ -> },
            onSwapOriginAndDestination = {},
            onLaunchTripPair = {},
            onTogglePinTrip = {},
            onRetryConnection = {},
            onFetchViaGps = {},
            onDismissOriginGpsResults = {},
            onDestQueryChanged = { _, _ -> },
            onSelectDestStop = { _, _ -> },
            onAddExtraDestination = {},
            onRemoveExtraDestination = {},
            onGoToMainScreen = {},
            onBackToSetup = {},
            onRefreshNow = {},
            onOpenSettings = {},
            onCloseSettings = {},
            onOpenAbout = {},
            onCloseAbout = {},
            onSelectThemeMode = {},
            onSelectJourneyAlertMode = {},
            onToggleExpectedBusLocation = {},
            onSelectDefaultTrackViewMode = {},
            onSelectTrackViewMode = {},
            onBusClick = {},
            onDismissBusDetails = {},
            onToggleBusAlarm = {},
            onClearWatchedAlarm = {},
            onStartJourney = { _, _ -> },
            onSelectJourneyRouteOption = {},
            onToggleDestPreAlert = {},
            onToggleCustomStopAlert = {},
            onBackFromJourney = {},
            onResumeJourney = {},
            onEndJourney = {},
            onCloseJourneySummary = {},
            onPlanReturnJourney = {},
        )
    }
}

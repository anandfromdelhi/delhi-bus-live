package com.delhibus.live.ui.corridor

import android.Manifest
import android.content.Intent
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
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
import com.delhibus.live.model.InterchangeSuggestionDto
import com.delhibus.live.model.JourneyAlertMode
import com.delhibus.live.model.JourneyRouteOptionDto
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
        onInterchangeQueryChanged = viewModel::onInterchangeQueryChanged,
        onSelectInterchangeStop = { stop -> viewModel.selectInterchangeStop(stop, launchIfOnMain = true) },
        onClearInterchangeStop = viewModel::clearInterchangeStop,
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
    onInterchangeQueryChanged: (String) -> Unit,
    onSelectInterchangeStop: (StopDto) -> Unit,
    onClearInterchangeStop: () -> Unit,
    onSetActiveSetupField: (SetupField?) -> Unit,
    onSwapOriginAndDestination: () -> Unit,
    onLaunchTripPair: (SavedTripPair) -> Unit,
    onTogglePinTrip: (SavedTripPair) -> Unit,
    onRetryConnection: () -> Unit,
    onFetchViaGps: () -> Unit,
    onDismissOriginGpsResults: () -> Unit,
    onDestQueryChanged: (String) -> Unit,
    onSelectDestStop: (StopDto) -> Unit,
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
    onBusClick: (ApproachingBusDto) -> Unit,
    onDismissBusDetails: () -> Unit,
    onToggleBusAlarm: (ApproachingBusDto) -> Unit,
    onClearWatchedAlarm: () -> Unit,
    onStartJourney: (List<String>, StopDto?) -> Unit,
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
                journeyAlertMode = state.journeyAlertMode,
                useExpectedBusLocation = state.useExpectedBusLocation,
                onSelectThemeMode = onSelectThemeMode,
                onSelectJourneyAlertMode = onSelectJourneyAlertMode,
                onToggleExpectedBusLocation = onToggleExpectedBusLocation,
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
                onInterchangeQueryChanged = onInterchangeQueryChanged,
                onSelectInterchangeStop = onSelectInterchangeStop,
                onClearInterchangeStop = onClearInterchangeStop,
                onDestQueryChanged = onDestQueryChanged,
                onSelectDestStop = onSelectDestStop,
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
                onSelectInterchangeStop = onSelectInterchangeStop,
                onClearInterchangeStop = onClearInterchangeStop,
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
    onInterchangeQueryChanged: (String) -> Unit,
    onSelectInterchangeStop: (StopDto) -> Unit,
    onClearInterchangeStop: () -> Unit,
    onDestQueryChanged: (String) -> Unit,
    onSelectDestStop: (StopDto) -> Unit,
    onSetActiveSetupField: (SetupField?) -> Unit,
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
            onSetActiveSetupField(null)
        }
    }

    val canSearchBuses = state.destQuery.isNotBlank() &&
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
                                    onSetActiveSetupField(SetupField.START)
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
                                        onSetActiveSetupField(null)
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

                // Optional interchange stop input
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = state.interchangeQuery,
                        onValueChange = onInterchangeQueryChanged,
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    onSetActiveSetupField(SetupField.INTERCHANGE)
                                }
                            },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        placeholder = {
                            Text(
                                text = "Interchange bus stop (optional)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            if (activeField == SetupField.INTERCHANGE) {
                                IconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onSetActiveSetupField(null)
                                    },
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Done")
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.AltRoute,
                                    contentDescription = null,
                                    tint = DeepTealAccent,
                                )
                            }
                        },
                        trailingIcon = {
                            if (state.interchangeQuery.isNotEmpty() || state.selectedInterchangeStop != null) {
                                IconButton(onClick = onClearInterchangeStop) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear interchange")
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
                        onValueChange = onDestQueryChanged,
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    onSetActiveSetupField(SetupField.DESTINATION)
                                }
                            },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        placeholder = {
                            Text(
                                text = if (state.selectedOriginStop != null) {
                                    "Final bus stop on this route"
                                } else {
                                    "Final bus stop"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            if (activeField == SetupField.DESTINATION) {
                                IconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onSetActiveSetupField(null)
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
                                    IconButton(onClick = { onDestQueryChanged("") }) {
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

                if (!isExpanded &&
                    state.selectedInterchangeStop == null &&
                    state.selectedOriginStop != null &&
                    state.destQuery.isNotBlank() &&
                    (state.isLoadingInterchangeSuggestions || state.interchangeSuggestions.isNotEmpty())
                ) {
                    InterchangeSuggestionsPromptCard(
                        suggestions = state.interchangeSuggestions,
                        isLoading = state.isLoadingInterchangeSuggestions,
                        onSelectInterchange = { sugg ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            focusManager.clearFocus()
                            onSelectInterchangeStop(sugg.stop)
                        },
                    )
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
                        onSetActiveSetupField(null)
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

            SetupField.INTERCHANGE -> {
                val showSuggested = state.interchangeQuery.isBlank()
                val searchList = state.interchangeSearchResults
                val fallbackReachable = state.reachableDestStops
                val isLoading = if (showSuggested) {
                    state.isLoadingInterchangeSuggestions || state.isLoadingReachableDests
                } else {
                    state.isInterchangeSearching
                }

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
                        text = if (showSuggested) {
                            if (state.interchangeSuggestions.isNotEmpty()) {
                                "Recommended interchange stops"
                            } else {
                                "Intermediate stops on this route"
                            }
                        } else {
                            "Matching interchange stops"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        focusManager.clearFocus()
                        onSetActiveSetupField(null)
                    }) {
                        Text("Done")
                    }
                }
                if (showSuggested && state.interchangeSuggestions.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.interchangeSuggestions, key = { "via_sugg_${it.stop.stopId}" }) { sugg ->
                            InterchangeSuggestionRowCard(
                                suggestion = sugg,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    focusManager.clearFocus()
                                    onSelectInterchangeStop(sugg.stop)
                                },
                            )
                        }
                    }
                } else {
                    val listToShow = if (showSuggested) fallbackReachable else searchList
                    val grouped = remember(listToShow) { groupOppositeRoadStops(listToShow) }
                    if (listToShow.isEmpty() && !isLoading) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Text(
                                text = "Type an intermediate interchange stop name above.",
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
                            items(grouped, key = { "via_${it.key}" }) { group ->
                                StopGroupCard(
                                    group = group,
                                    selectedStopId = state.selectedInterchangeStop?.stopId,
                                    onSelectStop = { stop ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        focusManager.clearFocus()
                                        onSelectInterchangeStop(stop)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            SetupField.DESTINATION -> {
                val showReachable = state.destQuery.isBlank() && state.selectedOriginStop != null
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
                        onSetActiveSetupField(null)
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
                            text = if (state.destQuery.isBlank()) {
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
                        items(grouped, key = { "dest_${it.key}" }) { group ->
                            StopGroupCard(
                                group = group,
                                selectedStopId = state.selectedDestStop?.stopId,
                                onSelectStop = { stop ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    focusManager.clearFocus()
                                    onSelectDestStop(stop)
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
                        text = pair.dest.name,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                val subtitle = buildString {
                    if (pair.viaStop != null) {
                        append("Via ${pair.viaStop.name} • ")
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
private fun InterchangeSuggestionsPromptCard(
    suggestions: List<InterchangeSuggestionDto>,
    isLoading: Boolean,
    onSelectInterchange: (InterchangeSuggestionDto) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SkyBlueLight.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, DeepTealAccent.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.AltRoute,
                    contentDescription = null,
                    tint = DeepTealAccent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "More buses via an interchange stop",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (isLoading && suggestions.isEmpty()) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                Text(
                    text = "Tap a stop to also see buses that take you there for an onward transfer:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(suggestions, key = { it.stop.stopId }) { sugg ->
                        val totalLive = sugg.leg1LiveBuses + sugg.leg2LiveBuses
                        Surface(
                            onClick = { onSelectInterchange(sugg) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, DeepTealAccent.copy(alpha = 0.4f)),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = sugg.stop.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = DeepTealAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val badge = buildString {
                                    append("+${sugg.extraLeg1Count.coerceAtLeast(1)} routes")
                                    if (totalLive > 0) append(" • $totalLive live")
                                }
                                Text(
                                    text = badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun InterchangeSuggestionRowCard(
    suggestion: InterchangeSuggestionDto,
    onClick: () -> Unit,
) {
    val l1Text = suggestion.leg1RouteNumbers.take(3).joinToString(", ")
    val l2Text = suggestion.leg2RouteNumbers.take(3).joinToString(", ")
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, DeepTealAccent.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.AltRoute,
                contentDescription = null,
                tint = DeepTealAccent,
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = suggestion.stop.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Leg 1: ${suggestion.leg1RouteCount} routes ($l1Text) → Leg 2: ${suggestion.leg2RouteCount} routes ($l2Text)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val live = suggestion.leg1LiveBuses + suggestion.leg2LiveBuses
            if (live > 0) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Celadon,
                ) {
                    Text(
                        text = "$live live",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = DeepInk,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MainTrackScreen(
    state: CorridorUiState,
    onBackToSetup: () -> Unit,
    onSelectInterchangeStop: (StopDto) -> Unit,
    onClearInterchangeStop: () -> Unit,
    onRefreshNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onBusClick: (ApproachingBusDto) -> Unit,
    onClearWatchedAlarm: () -> Unit,
    onStartJourney: (List<String>, StopDto?) -> Unit,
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

                // Selected interchange chip or suggested interchange banner
                val activeInterchange = state.corridors?.interchange ?: state.selectedInterchangeStop
                val mainSuggested = state.corridors?.suggestedInterchanges.orEmpty()
                val directLiveCount = state.corridors?.corridors
                    ?.filter { it.corridorKind != "interchange" }
                    ?.sumOf { it.approachingBuses.size } ?: 0

                if (activeInterchange != null) {
                    Surface(
                        color = SkyBlueLight.copy(alpha = 0.32f),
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
                                    imageVector = Icons.AutoMirrored.Filled.AltRoute,
                                    contentDescription = null,
                                    tint = DeepTealAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Via interchange: ${activeInterchange.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "Remove",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = DeepOrchidAccent,
                                modifier = Modifier
                                    .clickable { onClearInterchangeStop() }
                                    .padding(horizontal = 6.dp),
                            )
                        }
                    }
                } else if (state.corridors != null && directLiveCount == 0 && mainSuggested.isNotEmpty()) {
                    val topSugg = mainSuggested.first()
                    Surface(
                        color = SkyBlueLight.copy(alpha = 0.25f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "More buses via ${topSugg.stop.name} (+${topSugg.extraLeg1Count.coerceAtLeast(1)} routes)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "Show via",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = DeepTealAccent,
                                modifier = Modifier
                                    .clickable { onSelectInterchangeStop(topSugg.stop) }
                                    .padding(horizontal = 6.dp),
                            )
                        }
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
                    val topSugg = state.corridors.suggestedInterchanges.firstOrNull()
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "No direct buses from ${state.corridors.origin?.name ?: "this stop"} to ${state.destQuery}.",
                            style = MaterialTheme.typography.titleSmall,
                            textAlign = TextAlign.Center,
                        )
                        if (topSugg != null) {
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { onSelectInterchangeStop(topSugg.stop) }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.AltRoute,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Try via ${topSugg.stop.name}")
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = onBackToSetup) {
                            Text("Change Stops")
                        }
                    }
                }
                state.corridors != null -> {
                    MultiRoadPagerContent(
                        corridors = state.corridors,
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

@Composable
private fun MultiRoadPagerContent(
    corridors: CorridorsResponse,
    watchedVehicleId: String?,
    useExpectedBusLocation: Boolean,
    lastPollWallMs: Long,
    onBusClick: (ApproachingBusDto) -> Unit,
    onStartJourney: (List<String>, StopDto?) -> Unit,
) {
    val roads = corridors.corridors
    val originName = corridors.origin?.name ?: "Your Stop"

    if (roads.size == 1) {
        val road = roads.first()
        Column(modifier = Modifier.fillMaxSize()) {
            VerticalRoadLane(
                corridor = road,
                originName = originName,
                watchedVehicleId = watchedVehicleId,
                useExpectedBusLocation = useExpectedBusLocation,
                lastPollWallMs = lastPollWallMs,
                onBusClick = onBusClick,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            StartJourneyFooter(
                onClick = {
                    val target = if (road.corridorKind == "interchange") road.interchangeStop else null
                    onStartJourney(road.routeIds, target)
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
                val prefix = if (road.corridorKind == "interchange" && road.interchangeStop != null) {
                    "Via ${road.interchangeStop.name}"
                } else {
                    "Road ${idx + 1}"
                }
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
            VerticalRoadLane(
                corridor = roads[page],
                originName = originName,
                watchedVehicleId = watchedVehicleId,
                useExpectedBusLocation = useExpectedBusLocation,
                lastPollWallMs = lastPollWallMs,
                onBusClick = onBusClick,
            )
        }

        StartJourneyFooter(
            onClick = {
                val activeRoad = roads.getOrNull(pagerState.currentPage) ?: roads.first()
                val target = if (activeRoad.corridorKind == "interchange") activeRoad.interchangeStop else null
                onStartJourney(activeRoad.routeIds, target)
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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            modifier = Modifier
                .fillMaxWidth()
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
    }
}

@Composable
private fun BusDetailsSheetContent(
    bus: ApproachingBusDto,
    details: BusDetailsResponse?,
    isLoading: Boolean,
    error: String?,
    watchedAlarm: WatchedBusAlarm?,
    useExpectedBusLocation: Boolean,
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

    // Stops away between bus current stop and user's origin stand
    val stopsAway = remember(stops, effectiveCurrentSeq) {
        val curIdx = if (effectiveCurrentSeq != null) {
            stops.indexOfFirst { it.sequence == effectiveCurrentSeq }
        } else {
            stops.indexOfFirst { it.isCurrentStop }
        }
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
            onInterchangeQueryChanged = {},
            onSelectInterchangeStop = {},
            onClearInterchangeStop = {},
            onSetActiveSetupField = {},
            onSwapOriginAndDestination = {},
            onLaunchTripPair = {},
            onTogglePinTrip = {},
            onRetryConnection = {},
            onFetchViaGps = {},
            onDismissOriginGpsResults = {},
            onDestQueryChanged = {},
            onSelectDestStop = {},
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
            onBusClick = {},
            onDismissBusDetails = {},
            onToggleBusAlarm = {},
            onClearWatchedAlarm = {},
            onStartJourney = { _, _ -> },
            onSelectJourneyRouteOption = {},
            onEndJourney = {},
            onCloseJourneySummary = {},
            onPlanReturnJourney = {},
        )
    }
}

package com.cityzip.live.ui.corridor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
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
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cityzip.live.APP_PREFS_NAME
import com.cityzip.live.R
import com.cityzip.live.feed.AppAdBannerDto
import com.cityzip.live.feed.AppFeedManager
import com.cityzip.live.feed.AppFeedUiState
import com.cityzip.live.localizedBusTypeLabel
import com.cityzip.live.localizedFuelLabel
import com.cityzip.live.localizedTowardsLabel
import com.cityzip.live.location.LocationHelper
import com.cityzip.live.model.AppLanguage
import com.cityzip.live.network.CityZipApiClient
import com.cityzip.live.model.ApproachingBusDto
import com.cityzip.live.model.BusDetailsResponse
import com.cityzip.live.model.CorridorsResponse
import com.cityzip.live.model.InterchangeSuggestionDto
import com.cityzip.live.model.JourneyAlertMode
import com.cityzip.live.model.JourneyRouteOptionDto
import com.cityzip.live.model.LastMileFeederDto
import com.cityzip.live.model.LiveTrackViewMode
import com.cityzip.live.model.MetroJourneyResponse
import com.cityzip.live.model.MetroJourneyRouteOptionDto
import com.cityzip.live.model.MetroJourneyViewMode
import com.cityzip.live.model.MetroStationDto
import com.cityzip.live.model.MetroSuggestionDto
import com.cityzip.live.model.NearbyBusDto
import com.cityzip.live.model.PlaceSearchItemDto
import com.cityzip.live.model.RouteSearchItemDto
import com.cityzip.live.model.SelectedPlace
import com.cityzip.live.model.RouteStopDetailDto
import com.cityzip.live.model.SampleCorridorData
import com.cityzip.live.model.SavedTripPair
import com.cityzip.live.model.StopDto
import com.cityzip.live.model.TransitMode
import com.cityzip.live.model.WatchedBusAlarm
import com.cityzip.live.ui.journey.JourneyEndScreen
import com.cityzip.live.ui.journey.JourneyTrackScreen
import com.cityzip.live.ui.metro.MetroJourneyPlannerScreen
import com.cityzip.live.ui.metro.MetroJourneyResultScreen
import com.cityzip.live.ui.metro.MetroMapScreen
import com.cityzip.live.ui.metro.MetroStationDetailScreen
import com.cityzip.live.ui.metro.MetroUiState
import com.cityzip.live.ui.metro.MetroViewModel
import com.cityzip.live.ui.theme.AppThemeMode
import com.cityzip.live.ui.theme.BabyBlueIce
import com.cityzip.live.ui.theme.Celadon
import com.cityzip.live.ui.theme.DeepBlueAccent
import com.cityzip.live.ui.theme.DeepGreenAccent
import com.cityzip.live.ui.theme.DeepInk
import com.cityzip.live.ui.theme.DeepOrchidAccent
import com.cityzip.live.ui.theme.DeepPurpleAccent
import com.cityzip.live.ui.theme.DeepTealAccent
import com.cityzip.live.ui.theme.CityZipTheme
import com.cityzip.live.ui.theme.ElectricAqua
import com.cityzip.live.ui.theme.Periwinkle
import com.cityzip.live.ui.theme.PinkOrchid
import com.cityzip.live.ui.theme.SkyBlueLight
import com.cityzip.live.ui.theme.SoftCyan
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun CorridorRoute(
    viewModel: CorridorViewModel = viewModel(),
    metroViewModel: MetroViewModel = viewModel(),
    playUpdateReadyToInstall: Boolean = false,
    onRestartToInstallUpdate: () -> Unit = {},
    onDismissPlayUpdateBanner: () -> Unit = {},
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val metroState by metroViewModel.uiState.collectAsStateWithLifecycle()
    val appFeedState by AppFeedManager.state.collectAsStateWithLifecycle()
    var pendingGpsUserTap by remember { mutableStateOf(false) }
    var pendingNearbyGpsTap by remember { mutableStateOf(false) }
    var pendingMetroGpsTap by remember { mutableStateOf(false) }
    var pendingStartJourney by remember { mutableStateOf<Pair<List<String>, StopDto?>?>(null) }
    var pendingStartMetroNav by remember { mutableStateOf<MetroJourneyRouteOptionDto?>(null) }
    var pendingDisclosureAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingMicDisclosureAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val prefs = remember(context) {
        context.getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun launchMetroNavigation(
        metroRoute: MetroJourneyRouteOptionDto,
        jRes: MetroJourneyResponse,
    ) {
        metroViewModel.setJourneyViewMode(MetroJourneyViewMode.DELHI_MAP)
        viewModel.startMetroJourney(metroRoute, jRes.fromStation, jRes.toStation)
    }

    fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.updateMetroMicListenerEnabled(true)
        }
        val pendingMetro = pendingStartMetroNav
        pendingStartMetroNav = null
        val jRes = metroState.journeyResponse
        if (pendingMetro != null && jRes != null) {
            launchMetroNavigation(pendingMetro, jRes)
        }
    }

    fun runWithMicDisclosure(onProceed: () -> Unit) {
        val accepted = prefs.getBoolean("mic_disclosure_accepted_v1", false)
        if (accepted || hasMicPermission()) {
            onProceed()
        } else {
            pendingMicDisclosureAction = onProceed
        }
    }

    fun runWithLocationDisclosure(action: () -> Unit) {
        val accepted = prefs.getBoolean("location_disclosure_accepted_v1", false)
        if (accepted || LocationHelper.hasLocationPermission(context)) {
            action()
        } else {
            pendingDisclosureAction = action
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        val fromTap = pendingGpsUserTap
        val fromNearby = pendingNearbyGpsTap
        val fromMetro = pendingMetroGpsTap
        pendingGpsUserTap = false
        pendingNearbyGpsTap = false
        pendingMetroGpsTap = false
        viewModel.onLocationPermissionResult(ok)
        if (ok && fromTap) {
            viewModel.fetchViaGps(autoSelectIfEmpty = false, showResults = true)
        }
        if (ok && fromNearby) {
            viewModel.fetchGpsAndLoadNearbyBuses()
        }
        if (ok && fromMetro) {
            metroViewModel.fetchNearestMetroViaGps(state.serverUrl)
        }
    }

    val journeyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val locGranted = LocationHelper.hasLocationPermission(context) ||
            (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        viewModel.onLocationPermissionResult(locGranted, autoFetchIfEmpty = false)
        val pending = pendingStartJourney
        pendingStartJourney = null
        if (pending != null) {
            viewModel.startJourney(
                pending.first,
                pending.second,
                returnStep = if (state.step == AppStep.JOURNEY_PLANNER) AppStep.JOURNEY_PLANNER else AppStep.MAIN_TRACK
            )
        }
        val pendingMetro = pendingStartMetroNav
        val jRes = metroState.journeyResponse
        if (pendingMetro != null && jRes != null) {
            if (state.metroMicListenerEnabled && !hasMicPermission()) {
                runWithMicDisclosure {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            } else {
                pendingStartMetroNav = null
                launchMetroNavigation(pendingMetro, jRes)
            }
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (state.hasLocationPermission) {
            viewModel.fetchViaGps(autoSelectIfEmpty = true, showResults = false)
        }
        AppFeedManager.refreshIfStaleAsync(context, state.serverUrl)
    }

    if (!state.showSettingsScreen && !state.showAboutScreen) {
        when (state.step) {
            AppStep.HOME -> Unit
            AppStep.ROUTE_SETUP -> Unit
            AppStep.MAIN_TRACK -> BackHandler { viewModel.backToOriginStep() }
            AppStep.NEARBY_BUSES_MAP -> BackHandler { viewModel.openHomeScreen() }
            AppStep.ROUTE_SEARCH -> BackHandler { viewModel.openHomeScreen() }
            AppStep.ROUTE_DETAILS -> BackHandler { viewModel.backFromRouteDetails() }
            AppStep.ROUTE_MAP -> BackHandler { viewModel.backFromRouteMap() }
            AppStep.JOURNEY_PLANNER -> BackHandler { viewModel.openHomeScreen() }
            AppStep.JOURNEY_TRACK -> Unit
            AppStep.JOURNEY_END -> Unit
            AppStep.METRO_MAP -> BackHandler { viewModel.openHomeScreen() }
            AppStep.METRO_STATION_DETAILS -> BackHandler { viewModel.backFromMetroStationDetails() }
            AppStep.METRO_JOURNEY_PLANNER -> BackHandler(enabled = metroState.activePlannerField == null) { viewModel.backToMetroMap() }
            AppStep.METRO_JOURNEY_RESULT -> BackHandler { viewModel.openMetroJourneyPlannerStep() }
            AppStep.SCHEDULE_BUS_ALERT -> BackHandler { viewModel.backFromScheduleBusAlert() }
            AppStep.HELP_AND_COMPLAINTS -> BackHandler { viewModel.openHomeScreen() }
            AppStep.APP_FEEDBACK -> BackHandler { viewModel.openHomeScreen() }
        }
    }

    LaunchedEffect(state.step) {
        if (state.step == AppStep.METRO_MAP ||
            state.step == AppStep.METRO_JOURNEY_PLANNER ||
            state.step == AppStep.METRO_JOURNEY_RESULT
        ) {
            metroViewModel.ensureSchematicLoaded(state.serverUrl)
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
                runWithLocationDisclosure {
                    pendingGpsUserTap = true
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        )
                    )
                }
            }
        },
        onDismissOriginGpsResults = viewModel::dismissOriginGpsResults,
        onDestQueryChanged = viewModel::onDestQueryChanged,
        onSelectDestStop = viewModel::selectDestStop,
        onSelectOriginPlaceItem = viewModel::selectOriginPlaceItem,
        onSelectOriginPlace = viewModel::selectOriginPlace,
        onSelectDestPlaceItem = viewModel::selectDestPlaceItem,
        onSelectDestPlace = viewModel::selectDestPlace,
        onSelectInterchangeVia = viewModel::selectInterchangeVia,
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
        onSelectAppLanguage = viewModel::updateAppLanguage,
        onSelectJourneyAlertMode = viewModel::updateJourneyAlertMode,
        onToggleExpectedBusLocation = viewModel::updateUseExpectedBusLocation,
        onSelectDefaultTrackViewMode = viewModel::updateDefaultTrackViewMode,
        onToggleFloatingBubble = viewModel::updateFloatingBubbleEnabled,
        onToggleAutoStartBubble = viewModel::updateAutoStartBubbleOnJourney,
        onToggleMetroMicListener = { enabled ->
            if (enabled && !hasMicPermission()) {
                runWithMicDisclosure {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            } else {
                viewModel.updateMetroMicListenerEnabled(enabled)
            }
        },
        onSelectDefaultMetroViewMode = viewModel::updateDefaultMetroViewMode,
        onToggleDefaultDelhiMap3dNav = viewModel::updateDefaultDelhiMap3dNav,
        onUpdatePreArrivalLeadSec = viewModel::updatePreArrivalAlertLeadSec,
        onConfirmArrival = viewModel::confirmJourneyArrival,
        onDismissArrivalPrompt = viewModel::dismissArrivalPrompt,
        onSelectTrackViewMode = viewModel::setActiveTrackViewMode,
        onToggleMetroOverlay = viewModel::toggleMetroOverlayOnMap,
        onBusClick = viewModel::onBusClicked,
        onDismissBusDetails = viewModel::onDismissBusDetails,
        onToggleBusAlarm = { bus, leadStops ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            viewModel.toggleBusAlarm(bus, leadStops)
        },
        onClearWatchedAlarm = viewModel::clearWatchedAlarm,
        onStartJourney = { routeIds, targetStop ->
            val missingPermissions = buildList {
                if (!LocationHelper.hasLocationPermission(context)) {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (missingPermissions.isEmpty()) {
                viewModel.startJourney(routeIds, targetStop)
            } else if (!LocationHelper.hasLocationPermission(context)) {
                runWithLocationDisclosure {
                    pendingStartJourney = routeIds to targetStop
                    journeyPermissionLauncher.launch(missingPermissions.toTypedArray())
                }
            } else {
                pendingStartJourney = routeIds to targetStop
                journeyPermissionLauncher.launch(missingPermissions.toTypedArray())
            }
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
        onOpenChangeJourneyLastStop = viewModel::openChangeJourneyLastStop,
        onDismissChangeJourneyLastStop = viewModel::dismissChangeJourneyLastStop,
        onJourneyChangeStopQueryChanged = viewModel::onJourneyChangeStopQueryChanged,
        onChangeJourneyLastStop = viewModel::changeJourneyLastStop,
        onBackFromJourney = viewModel::returnToUpcomingBusesFromJourney,
        onResumeJourney = viewModel::resumeActiveJourney,
        onEndJourney = viewModel::endJourney,
        onToggleJourneyGpsPause = viewModel::toggleJourneyGpsPause,
        onCloseJourneySummary = viewModel::closeJourneySummaryToTracker,
        onPlanReturnJourney = viewModel::startReturnTripFromSummary,
        onOpenHome = viewModel::openHomeScreen,
        onOpenTile1 = viewModel::openTile1UpcomingBuses,
        onOpenTile2 = viewModel::openTile2NearbyBuses,
        onOpenTile3 = viewModel::openTile3RouteSearch,
        onOpenTile4 = viewModel::openTile4JourneyPlanner,
        onOpenTile5 = {
            metroViewModel.ensureSchematicLoaded(state.serverUrl)
            viewModel.openTile5MetroMap()
        },
        onOpenTile6MetroNav = {
            metroViewModel.ensureSchematicLoaded(state.serverUrl)
            viewModel.openMetroJourneyPlannerStep()
        },
        onStartMetroNavigation = { metroRoute ->
            val jRes = metroState.journeyResponse
            if (jRes != null) {
                val missingPermissions = buildList {
                    if (!LocationHelper.hasLocationPermission(context)) {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                if (missingPermissions.isEmpty()) {
                    if (state.metroMicListenerEnabled && !hasMicPermission()) {
                        pendingStartMetroNav = metroRoute
                        runWithMicDisclosure {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    } else {
                        launchMetroNavigation(metroRoute, jRes)
                    }
                } else if (!LocationHelper.hasLocationPermission(context)) {
                    runWithLocationDisclosure {
                        pendingStartMetroNav = metroRoute
                        journeyPermissionLauncher.launch(missingPermissions.toTypedArray())
                    }
                } else {
                    pendingStartMetroNav = metroRoute
                    journeyPermissionLauncher.launch(missingPermissions.toTypedArray())
                }
            }
        },
        metroState = metroState,
        metroViewModel = metroViewModel,
        onMetroStationTap = { stopId ->
            val retStep = if (state.step == AppStep.METRO_JOURNEY_RESULT) {
                AppStep.METRO_JOURNEY_RESULT
            } else {
                AppStep.METRO_MAP
            }
            metroViewModel.openStationDetails(state.serverUrl, stopId)
            viewModel.openMetroStationDetailsStep(returnStep = retStep)
        },
        onMetroBackFromStationDetails = viewModel::backFromMetroStationDetails,
        onMetroOpenJourneyPlanner = viewModel::openMetroJourneyPlannerStep,
        onMetroBackToMap = viewModel::backToMetroMap,
        onMetroOpenJourneyResult = viewModel::openMetroJourneyResultStep,
        onMetroRequestNearestGps = {
            if (state.hasLocationPermission) {
                metroViewModel.fetchNearestMetroViaGps(state.serverUrl)
            } else {
                runWithLocationDisclosure {
                    pendingMetroGpsTap = true
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        )
                    )
                }
            }
        },
        onRefreshNearbyBuses = viewModel::refreshNearbyBusesNow,
        onRequestNearbyGps = {
            if (state.hasLocationPermission) {
                viewModel.fetchGpsAndLoadNearbyBuses()
            } else {
                runWithLocationDisclosure {
                    pendingNearbyGpsTap = true
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        )
                    )
                }
            }
        },
        onNearbyViewportChanged = viewModel::onNearbyMapViewportChanged,
        onSelectNearbyFilter = viewModel::setNearbyBusesFilter,
        onNearbyBusClick = viewModel::onNearbyBusClicked,
        onDismissNearbyBusDetails = viewModel::dismissNearbyBusDetails,
        onRouteSearchQueryChanged = viewModel::onRouteSearchQueryChanged,
        onSelectRouteSearchItem = { item -> viewModel.openRouteDetails(item.routeId) },
        onFlipRouteDirection = viewModel::flipRouteDetailsDirection,
        onOpenRouteMap = viewModel::openRouteMap,
        onOpenApproachingBusMap = viewModel::openApproachingBusMap,
        onRefreshRouteMap = viewModel::refreshRouteMapNow,
        onBackFromRouteDetails = viewModel::backFromRouteDetails,
        onBackFromRouteMap = viewModel::backFromRouteMap,
        onOpenScheduleBusAlert = { routeId, stopId ->
            viewModel.openScheduleBusAlert(routeId, preselectedStopId = stopId)
        },
        onFlipScheduleAlertDirection = viewModel::flipScheduleAlertDirection,
        onSaveScheduledBusAlert = viewModel::createScheduledBusAlert,
        onToggleScheduledBusAlert = viewModel::toggleScheduledBusAlert,
        onDeleteScheduledBusAlert = viewModel::deleteScheduledBusAlert,
        onRefreshScheduledBusAlerts = viewModel::refreshScheduledAlerts,
        onOpenRouteSearchFromSettings = {
            viewModel.setShowSettingsScreen(false)
            viewModel.openTile3RouteSearch()
        },
        onBackFromScheduleBusAlert = viewModel::backFromScheduleBusAlert,
        onOpenHelpAndComplaints = viewModel::openHelpAndComplaints,
        onOpenAppFeedback = viewModel::openAppFeedback,
        apiClient = viewModel.apiClient,
        onLaunchJourneyFromPlanner = {
            val missingPermissions = buildList {
                if (!LocationHelper.hasLocationPermission(context)) {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (missingPermissions.isEmpty()) {
                viewModel.launchJourneyFromPlanner()
            } else {
                val destStop = state.selectedDestStop ?: StopDto(
                    stopId = "q_${state.destQuery.trim().lowercase()}",
                    name = state.destQuery.trim(),
                    lat = 0.0,
                    lon = 0.0,
                )
                if (!LocationHelper.hasLocationPermission(context)) {
                    runWithLocationDisclosure {
                        pendingStartJourney = emptyList<String>() to destStop
                        journeyPermissionLauncher.launch(missingPermissions.toTypedArray())
                    }
                } else {
                    pendingStartJourney = emptyList<String>() to destStop
                    journeyPermissionLauncher.launch(missingPermissions.toTypedArray())
                }
            }
        },
        appFeedState = appFeedState,
        onRefreshAppFeed = { AppFeedManager.refreshIfStaleAsync(context, state.serverUrl, force = true) },
        onDismissAnnouncement = { annId -> AppFeedManager.dismissAnnouncement(context, annId) },
        onAdImpression = { adId -> AppFeedManager.recordAdImpression(state.serverUrl, adId) },
        onAdOpenConfirmed = { ad ->
            AppFeedManager.recordAdClick(state.serverUrl, ad.id)
            AppFeedManager.openExternalDestination(context, ad.targetUrl)
        },
        playUpdateReadyToInstall = playUpdateReadyToInstall,
        onRestartToInstallUpdate = onRestartToInstallUpdate,
        onDismissPlayUpdateBanner = onDismissPlayUpdateBanner,
    )

    val disclosureAction = pendingDisclosureAction
    if (disclosureAction != null) {
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
            icon = {
                Icon(
                    imageVector = Icons.Filled.MyLocation,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.location_disclosure_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.location_disclosure_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        prefs.edit().putBoolean("location_disclosure_accepted_v1", true).apply()
                        pendingDisclosureAction = null
                        disclosureAction()
                    },
                ) {
                    Text(stringResource(R.string.btn_continue))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingDisclosureAction = null
                        pendingGpsUserTap = false
                        pendingNearbyGpsTap = false
                        pendingMetroGpsTap = false
                        pendingStartJourney = null
                        pendingStartMetroNav = null
                    },
                ) {
                    Text(stringResource(R.string.btn_not_now))
                }
            },
        )
    }

    val micDisclosureAction = pendingMicDisclosureAction
    if (micDisclosureAction != null) {
        AlertDialog(
            onDismissRequest = {
                pendingMicDisclosureAction = null
                val pendingMetro = pendingStartMetroNav
                pendingStartMetroNav = null
                val jRes = metroState.journeyResponse
                if (pendingMetro != null && jRes != null) {
                    launchMetroNavigation(pendingMetro, jRes)
                }
            },
            icon = {
                Icon(
                    imageVector = Icons.Filled.Mic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.mic_disclosure_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.mic_disclosure_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        prefs.edit().putBoolean("mic_disclosure_accepted_v1", true).apply()
                        pendingMicDisclosureAction = null
                        micDisclosureAction()
                    },
                ) {
                    Text(stringResource(R.string.btn_enable_mic))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingMicDisclosureAction = null
                        viewModel.updateMetroMicListenerEnabled(false)
                        val pendingMetro = pendingStartMetroNav
                        pendingStartMetroNav = null
                        val jRes = metroState.journeyResponse
                        if (pendingMetro != null && jRes != null) {
                            launchMetroNavigation(pendingMetro, jRes)
                        }
                    },
                ) {
                    Text(stringResource(R.string.btn_skip_mic))
                }
            },
        )
    }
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
    onSelectOriginPlaceItem: (PlaceSearchItemDto) -> Unit = {},
    onSelectOriginPlace: (SelectedPlace) -> Unit = {},
    onSelectDestPlaceItem: (PlaceSearchItemDto, Int) -> Unit = { _, _ -> },
    onSelectDestPlace: (SelectedPlace, Int) -> Unit = { _, _ -> },
    onSelectInterchangeVia: (StopDto) -> Unit = {},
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
    onSelectAppLanguage: (AppLanguage) -> Unit = {},
    onSelectJourneyAlertMode: (JourneyAlertMode) -> Unit,
    onToggleExpectedBusLocation: (Boolean) -> Unit,
    onSelectDefaultTrackViewMode: (LiveTrackViewMode) -> Unit,
    onToggleFloatingBubble: (Boolean) -> Unit = {},
    onToggleAutoStartBubble: (Boolean) -> Unit = {},
    onToggleMetroMicListener: (Boolean) -> Unit = {},
    onSelectDefaultMetroViewMode: (MetroJourneyViewMode) -> Unit = {},
    onToggleDefaultDelhiMap3dNav: (Boolean) -> Unit = {},
    onUpdatePreArrivalLeadSec: (Int) -> Unit = {},
    onConfirmArrival: () -> Unit = {},
    onDismissArrivalPrompt: () -> Unit = {},
    onSelectTrackViewMode: (LiveTrackViewMode) -> Unit,
    onToggleMetroOverlay: () -> Unit = {},
    onBusClick: (ApproachingBusDto) -> Unit,
    onDismissBusDetails: () -> Unit,
    onToggleBusAlarm: (ApproachingBusDto, Int) -> Unit,
    onOpenApproachingBusMap: (ApproachingBusDto) -> Unit = {},
    onClearWatchedAlarm: () -> Unit,
    onStartJourney: (List<String>, StopDto?) -> Unit,
    onSelectJourneyRouteOption: (JourneyRouteOptionDto) -> Unit,
    onToggleDestPreAlert: (Boolean) -> Unit,
    onToggleCustomStopAlert: (Int) -> Unit,
    onOpenChangeJourneyLastStop: () -> Unit = {},
    onDismissChangeJourneyLastStop: () -> Unit = {},
    onJourneyChangeStopQueryChanged: (String) -> Unit = {},
    onChangeJourneyLastStop: (StopDto) -> Unit = {},
    onBackFromJourney: () -> Unit,
    onResumeJourney: () -> Unit,
    onEndJourney: () -> Unit,
    onToggleJourneyGpsPause: () -> Unit = {},
    onCloseJourneySummary: () -> Unit,
    onPlanReturnJourney: () -> Unit,
    onOpenHome: () -> Unit = {},
    onOpenTile1: () -> Unit = {},
    onOpenTile2: () -> Unit = {},
    onOpenTile3: () -> Unit = {},
    onOpenTile4: () -> Unit = {},
    onOpenTile5: () -> Unit = {},
    onOpenTile6MetroNav: () -> Unit = {},
    onStartMetroNavigation: (MetroJourneyRouteOptionDto) -> Unit = {},
    metroState: MetroUiState = MetroUiState(),
    metroViewModel: MetroViewModel? = null,
    onMetroStationTap: (String) -> Unit = {},
    onMetroBackFromStationDetails: () -> Unit = {},
    onMetroOpenJourneyPlanner: () -> Unit = {},
    onMetroBackToMap: () -> Unit = {},
    onMetroOpenJourneyResult: () -> Unit = {},
    onMetroRequestNearestGps: () -> Unit = {},
    onRefreshNearbyBuses: () -> Unit = {},
    onRequestNearbyGps: () -> Unit = {},
    onNearbyViewportChanged: (Double, Double, Int, Boolean, Boolean) -> Unit = { _, _, _, _, _ -> },
    onSelectNearbyFilter: (String) -> Unit = {},
    onNearbyBusClick: (NearbyBusDto) -> Unit = {},
    onDismissNearbyBusDetails: () -> Unit = {},
    onRouteSearchQueryChanged: (String) -> Unit = {},
    onSelectRouteSearchItem: (RouteSearchItemDto) -> Unit = {},
    onFlipRouteDirection: () -> Unit = {},
    onOpenRouteMap: () -> Unit = {},
    onRefreshRouteMap: () -> Unit = {},
    onBackFromRouteDetails: () -> Unit = {},
    onBackFromRouteMap: () -> Unit = {},
    onOpenScheduleBusAlert: (String, String?) -> Unit = { _, _ -> },
    onFlipScheduleAlertDirection: () -> Unit = {},
    onSaveScheduledBusAlert: (String, String, String, Int, Int, Int, Boolean) -> Unit = { _, _, _, _, _, _, _ -> },
    onToggleScheduledBusAlert: (Long, Boolean) -> Unit = { _, _ -> },
    onDeleteScheduledBusAlert: (Long) -> Unit = {},
    onRefreshScheduledBusAlerts: () -> Unit = {},
    onOpenRouteSearchFromSettings: () -> Unit = {},
    onBackFromScheduleBusAlert: () -> Unit = {},
    onOpenHelpAndComplaints: () -> Unit = {},
    onOpenAppFeedback: () -> Unit = {},
    apiClient: CityZipApiClient? = null,
    onLaunchJourneyFromPlanner: () -> Unit = {},
    appFeedState: AppFeedUiState = AppFeedUiState(),
    onRefreshAppFeed: () -> Unit = {},
    onDismissAnnouncement: (String) -> Unit = {},
    onAdImpression: (String) -> Unit = {},
    onAdOpenConfirmed: (AppAdBannerDto) -> Unit = {},
    playUpdateReadyToInstall: Boolean = false,
    onRestartToInstallUpdate: () -> Unit = {},
    onDismissPlayUpdateBanner: () -> Unit = {},
) {
    val navigateInternalRoute: (String) -> Unit = { route ->
        onCloseAbout()
        onCloseSettings()
        when (route) {
            "HOME" -> onOpenHome()
            "UPCOMING_BUSES" -> onOpenTile1()
            "NEARBY_BUSES" -> onOpenTile2()
            "ROUTE_SEARCH" -> onOpenTile3()
            "BUS_JOURNEY_PLANNER" -> onOpenTile4()
            "METRO_MAP" -> onOpenTile5()
            "METRO_JOURNEY_PLANNER" -> onOpenTile6MetroNav()
            "SETTINGS" -> onOpenSettings()
            else -> onOpenHome()
        }
    }

    val density = LocalDensity.current
    val isKeyboardOpen = WindowInsets.ime.getBottom(density) > 0
    val isLiveNavScreen = state.step == AppStep.JOURNEY_TRACK ||
        (state.step == AppStep.METRO_JOURNEY_RESULT &&
            state.activeJourneySession?.transitMode == TransitMode.METRO)
    val showBottomAdBar = appFeedState.globalBottomAd != null &&
        !isKeyboardOpen &&
        !state.showAboutScreen &&
        state.step != AppStep.HOME &&
        !isLiveNavScreen &&
        state.step != AppStep.JOURNEY_END &&
        state.activeSetupField == null &&
        metroState.activePlannerField == null
    val activeAnnouncement = appFeedState.activeAnnouncement
    val hasBottomDock = playUpdateReadyToInstall || activeAnnouncement != null || showBottomAdBar

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(
                    if (hasBottomDock) {
                        Modifier.consumeWindowInsets(
                            WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {
    when {
        state.showAboutScreen -> {
            AboutAppScreen(onBack = onCloseAbout)
        }
        state.showSettingsScreen -> {
            SettingsScreen(
                themeMode = state.themeMode,
                appLanguage = state.appLanguage,
                journeyAlertMode = state.journeyAlertMode,
                useExpectedBusLocation = state.useExpectedBusLocation,
                defaultTrackViewMode = state.defaultTrackViewMode,
                floatingBubbleEnabled = state.floatingBubbleEnabled,
                autoStartBubbleOnJourney = state.autoStartBubbleOnJourney,
                metroMicListenerEnabled = state.metroMicListenerEnabled,
                defaultMetroViewMode = state.defaultMetroViewMode,
                defaultDelhiMap3dNav = state.defaultDelhiMap3dNav,
                preArrivalAlertLeadSec = state.preArrivalAlertLeadSec,
                scheduledAlerts = state.scheduledAlerts,
                scheduledAlertsMaxActive = state.scheduledAlertsMaxActive,
                isLoadingScheduledAlerts = state.isLoadingScheduledAlerts,
                onRefreshScheduledAlerts = onRefreshScheduledBusAlerts,
                onToggleScheduledAlert = onToggleScheduledBusAlert,
                onDeleteScheduledAlert = onDeleteScheduledBusAlert,
                onOpenRouteSearchForAlert = onOpenRouteSearchFromSettings,
                advertiseText = appFeedState.advertiseText,
                isFeedLoading = appFeedState.isLoading,
                announcementHistory = appFeedState.announcementHistory,
                onRefreshFeed = onRefreshAppFeed,
                onAnnouncementAction = navigateInternalRoute,
                onSelectThemeMode = onSelectThemeMode,
                onSelectAppLanguage = onSelectAppLanguage,
                onSelectJourneyAlertMode = onSelectJourneyAlertMode,
                onToggleExpectedBusLocation = onToggleExpectedBusLocation,
                onSelectDefaultTrackViewMode = onSelectDefaultTrackViewMode,
                onToggleFloatingBubble = onToggleFloatingBubble,
                onToggleAutoStartBubble = onToggleAutoStartBubble,
                onToggleMetroMicListener = onToggleMetroMicListener,
                onSelectDefaultMetroViewMode = onSelectDefaultMetroViewMode,
                onToggleDefaultDelhiMap3dNav = onToggleDefaultDelhiMap3dNav,
                onUpdatePreArrivalLeadSec = onUpdatePreArrivalLeadSec,
                onOpenAbout = onOpenAbout,
                onBack = onCloseSettings,
            )
        }
        state.isServerUnavailable &&
            state.step != AppStep.HOME &&
            !(state.step == AppStep.MAIN_TRACK && state.corridors != null) &&
            !(state.step == AppStep.JOURNEY_TRACK && state.activeJourneySession != null) &&
            state.step != AppStep.METRO_MAP &&
            state.step != AppStep.METRO_STATION_DETAILS &&
            state.step != AppStep.METRO_JOURNEY_PLANNER &&
            state.step != AppStep.METRO_JOURNEY_RESULT &&
            state.step != AppStep.HELP_AND_COMPLAINTS -> {
            ServerDisconnectedScreen(
                isChecking = state.isCheckingConnection,
                showBack = state.step != AppStep.HOME,
                onRetry = onRetryConnection,
                onBack = onOpenHome,
                onOpenSettings = onOpenSettings,
            )
        }
        state.step == AppStep.HOME -> {
            HomeScreen(
                state = state,
                onTile1UpcomingBuses = onOpenTile1,
                onTile2NearbyBuses = onOpenTile2,
                onTile3RouteSearch = onOpenTile3,
                onTile4JourneyPlanner = onOpenTile4,
                onTile5MetroMap = onOpenTile5,
                onTile6MetroRouteNav = onOpenTile6MetroNav,
                onTile6BusRouteNav = onOpenTile4,
                onLaunchTripPair = onLaunchTripPair,
                onResumeJourney = onResumeJourney,
                onOpenSettings = onOpenSettings,
                onOpenHelpAndComplaints = onOpenHelpAndComplaints,
                onOpenAppFeedback = onOpenAppFeedback,
                onRetryConnection = onRetryConnection,
                onScanBusResult = { scanned ->
                    onOpenTile3()
                    onRouteSearchQueryChanged(scanned)
                },
                homeTopAd = appFeedState.homeTopAd,
                resolveAdMediaUrl = appFeedState::resolveMediaUrl,
                onAdImpression = onAdImpression,
                onAdOpenConfirmed = onAdOpenConfirmed,
            )
        }
        state.step == AppStep.ROUTE_SETUP -> {
            RouteSetupScreen(
                state = state,
                onOriginQueryChanged = onOriginQueryChanged,
                onSelectOriginStop = onSelectOriginStop,
                onSelectOriginPlaceItem = onSelectOriginPlaceItem,
                onSelectOriginPlace = onSelectOriginPlace,
                onDestQueryChanged = onDestQueryChanged,
                onSelectDestStop = onSelectDestStop,
                onSelectDestPlaceItem = onSelectDestPlaceItem,
                onSelectDestPlace = onSelectDestPlace,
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
                onBackToHome = onOpenHome,
            )
        }
        state.step == AppStep.NEARBY_BUSES_MAP -> {
            NearbyBusesMapScreen(
                state = state,
                onBack = onOpenHome,
                onRefresh = onRefreshNearbyBuses,
                onRequestGps = onRequestNearbyGps,
                onViewportChanged = onNearbyViewportChanged,
                onSelectFilter = onSelectNearbyFilter,
                onBusClicked = onNearbyBusClick,
                onDismissBusDetails = onDismissNearbyBusDetails,
            )
        }
        state.step == AppStep.ROUTE_SEARCH -> {
            RouteSearchScreen(
                state = state,
                onQueryChanged = onRouteSearchQueryChanged,
                onSelectRoute = onSelectRouteSearchItem,
                onBack = onOpenHome,
            )
        }
        state.step == AppStep.ROUTE_DETAILS -> {
            RouteDetailsScreen(
                state = state,
                onFlipDirection = onFlipRouteDirection,
                onOpenMap = onOpenRouteMap,
                onScheduleAlert = {
                    val rid = state.selectedRouteDetails?.routeId
                    if (!rid.isNullOrBlank()) {
                        onOpenScheduleBusAlert(rid, null)
                    }
                },
                onBack = onBackFromRouteDetails,
            )
        }
        state.step == AppStep.ROUTE_MAP -> {
            RouteMapScreen(
                state = state,
                onFlipDirection = onFlipRouteDirection,
                onRefresh = onRefreshRouteMap,
                onToggleMetroOverlay = onToggleMetroOverlay,
                onBack = onBackFromRouteMap,
            )
        }
        state.step == AppStep.JOURNEY_PLANNER -> {
            JourneyPlannerScreen(
                state = state,
                onOriginQueryChanged = onOriginQueryChanged,
                onSelectOriginStop = onSelectOriginStop,
                onSelectOriginPlaceItem = onSelectOriginPlaceItem,
                onSelectOriginPlace = onSelectOriginPlace,
                onDestQueryChanged = { q -> onDestQueryChanged(q, 0) },
                onSelectDestStop = { s -> onSelectDestStop(s, 0) },
                onSelectDestPlaceItem = { item -> onSelectDestPlaceItem(item, 0) },
                onSelectDestPlace = { place -> onSelectDestPlace(place, 0) },
                onSetActiveSetupField = { f -> onSetActiveSetupField(f, 0) },
                onFetchViaGps = onFetchViaGps,
                onStartJourneyWithAlerts = onLaunchJourneyFromPlanner,
                onBack = onOpenHome,
            )
        }
        state.step == AppStep.MAIN_TRACK -> {
            MainTrackScreen(
                state = state,
                onBackToSetup = onBackToSetup,
                onRefreshNow = onRefreshNow,
                onOpenSettings = onOpenSettings,
                onSelectTrackViewMode = onSelectTrackViewMode,
                onToggleMetroOverlay = onToggleMetroOverlay,
                onBusClick = onBusClick,
                onClearWatchedAlarm = onClearWatchedAlarm,
                onStartJourney = onStartJourney,
                onResumeJourney = onResumeJourney,
                onSelectInterchangeVia = onSelectInterchangeVia,
                onOpenMetroLeg = { fromSt, toSt ->
                    metroViewModel?.planRouteDirectly(
                        serverUrl = state.serverUrl,
                        fromStationId = fromSt.stopId,
                        toStationId = toSt.stopId,
                        defaultViewMode = state.defaultMetroViewMode,
                    ) {
                        onMetroOpenJourneyResult()
                    }
                },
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
                defaultDelhiMap3dNav = state.defaultDelhiMap3dNav,
                isChangeStopSheetOpen = state.isChangeJourneyStopSheetOpen,
                changeStopQuery = state.journeyChangeStopQuery,
                changeStopSearchResults = state.journeyChangeStopSearchResults,
                isSearchingChangeStops = state.isSearchingJourneyStops,
                currentRouteFullStops = state.journeyCurrentRouteFullStops,
                reachableStopsFromCurrent = state.journeyReachableStopsFromCurrent,
                isLoadingChangeStopOptions = state.isLoadingJourneyChangeOptions,
                isUpdatingJourneyRoute = state.isUpdatingJourneyRoute,
                changeStopError = state.journeyChangeRouteError,
                onSelectRouteOption = onSelectJourneyRouteOption,
                onToggleDestPreAlert = onToggleDestPreAlert,
                onToggleCustomStopAlert = onToggleCustomStopAlert,
                onOpenChangeLastStop = onOpenChangeJourneyLastStop,
                onDismissChangeLastStop = onDismissChangeJourneyLastStop,
                onChangeStopQueryChanged = onJourneyChangeStopQueryChanged,
                onSelectNewLastStop = onChangeJourneyLastStop,
                onToggleFloatingBubblePref = onToggleFloatingBubble,
                onConfirmArrival = onConfirmArrival,
                onDismissArrivalPrompt = onDismissArrivalPrompt,
                onBackToTracker = onBackFromJourney,
                onEndJourney = onEndJourney,
                onToggleGpsPause = onToggleJourneyGpsPause,
            )
        }
        state.step == AppStep.JOURNEY_END -> {
            val summary = state.journeySummary
            if (summary != null) {
                JourneyEndScreen(
                    summary = summary,
                    busEndContext = state.busEndContext,
                    isLoadingEndContext = state.isLoadingBusEndContext,
                    onBackToTracker = onCloseJourneySummary,
                    onPlanReturnJourney = {
                        if (summary.transitMode == com.cityzip.live.model.TransitMode.METRO) {
                            metroViewModel?.swapPlannerStations()
                        }
                        onPlanReturnJourney()
                    },
                )
            } else {
                onCloseJourneySummary()
            }
        }
        state.step == AppStep.METRO_MAP -> {
            MetroMapScreen(
                state = metroState,
                onSelectLineFilter = { metroViewModel?.selectLineFilter(it) },
                onSearchQueryChanged = { metroViewModel?.onMapSearchQueryChanged(it) },
                onSelectSearchResult = { metroViewModel?.focusStationOnMap(it) },
                filterStations = { q -> metroViewModel?.filterStationsLocally(q).orEmpty() },
                onStationTap = onMetroStationTap,
                onOpenPlanJourney = onMetroOpenJourneyPlanner,
                onBack = onOpenHome,
            )
        }
        state.step == AppStep.METRO_STATION_DETAILS -> {
            MetroStationDetailScreen(
                station = metroState.selectedStationDetails,
                isLoading = metroState.isLoadingStationDetails,
                errorMessage = metroState.stationDetailsError,
                onStartJourneyFromHere = { st ->
                    metroViewModel?.preparePlannerFromStation(st, asOrigin = true)
                    onMetroOpenJourneyPlanner()
                },
                onGoToThisStation = { st ->
                    metroViewModel?.preparePlannerFromStation(st, asOrigin = false)
                    onMetroOpenJourneyPlanner()
                },
                onBack = onMetroBackFromStationDetails,
            )
        }
        state.step == AppStep.METRO_JOURNEY_PLANNER -> {
            MetroJourneyPlannerScreen(
                state = metroState,
                filterStations = { q -> metroViewModel?.filterStationsLocally(q).orEmpty() },
                onFromQueryChanged = { metroViewModel?.onFromQueryChanged(it, serverUrl = state.serverUrl) },
                onToQueryChanged = { metroViewModel?.onToQueryChanged(it, serverUrl = state.serverUrl) },
                onSelectFromStation = { metroViewModel?.selectFromStation(it) },
                onSelectToStation = { metroViewModel?.selectToStation(it) },
                onSelectFromPlaceItem = { metroViewModel?.selectFromPlaceItem(it) },
                onSelectToPlaceItem = { metroViewModel?.selectToPlaceItem(it) },
                onSelectFromPlace = { metroViewModel?.selectFromPlace(it) },
                onSelectToPlace = { metroViewModel?.selectToPlace(it) },
                onSetActiveField = { metroViewModel?.setActivePlannerField(it) },
                onSwapStations = { metroViewModel?.swapPlannerStations() },
                onFetchNearestGps = onMetroRequestNearestGps,
                onSubmit = {
                    metroViewModel?.submitJourneyPlan(
                        serverUrl = state.serverUrl,
                        defaultViewMode = state.defaultMetroViewMode,
                    ) {
                        onMetroOpenJourneyResult()
                    }
                },
                onBack = onMetroBackToMap,
            )
        }
        state.step == AppStep.METRO_JOURNEY_RESULT -> {
            val jRes = metroState.journeyResponse
            if (jRes != null) {
                MetroJourneyResultScreen(
                    response = jRes,
                    schematic = metroState.schematic,
                    selectedRouteIndex = metroState.selectedRouteIndex,
                    viewMode = metroState.journeyViewMode,
                    activeSession = state.activeJourneySession,
                    defaultDelhiMap3dNav = state.defaultDelhiMap3dNav,
                    micListenerEnabled = state.metroMicListenerEnabled,
                    onSelectRouteOption = { metroViewModel?.selectRouteOption(it) },
                    onSelectViewMode = { metroViewModel?.setJourneyViewMode(it) },
                    onStationTap = onMetroStationTap,
                    onStartNavigation = onStartMetroNavigation,
                    onEndNavigation = onEndJourney,
                    onToggleMicListener = onToggleMetroMicListener,
                    onToggleFloatingBubblePref = onToggleFloatingBubble,
                    onConfirmArrival = onConfirmArrival,
                    onDismissArrivalPrompt = onDismissArrivalPrompt,
                    onBack = onMetroOpenJourneyPlanner,
                )
            } else {
                onMetroOpenJourneyPlanner()
            }
        }
        state.step == AppStep.SCHEDULE_BUS_ALERT -> {
            ScheduleBusAlertScreen(
                state = state,
                onFlipDirection = onFlipScheduleAlertDirection,
                onSaveAlert = onSaveScheduledBusAlert,
                onToggleAlert = onToggleScheduledBusAlert,
                onDeleteAlert = onDeleteScheduledBusAlert,
                onBack = onBackFromScheduleBusAlert,
            )
        }
        state.step == AppStep.HELP_AND_COMPLAINTS -> {
            HelpAndComplaintsScreen(onBack = onOpenHome)
        }
        state.step == AppStep.APP_FEEDBACK -> {
            if (apiClient != null) {
                AppFeedbackScreen(
                    serverUrl = state.serverUrl,
                    apiClient = apiClient,
                    onBack = onOpenHome,
                )
            } else {
                onOpenHome()
            }
        }
    }
        }

        if (hasBottomDock) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .navigationBarsPadding(),
            ) {
                if (playUpdateReadyToInstall) {
                    PlayUpdateReadyBanner(
                        onRestartToInstall = onRestartToInstallUpdate,
                        onDismiss = onDismissPlayUpdateBanner,
                    )
                }
                if (activeAnnouncement != null) {
                    BottomAnnouncementBanner(
                        announcement = activeAnnouncement,
                        onDismiss = onDismissAnnouncement,
                        onInternalAction = navigateInternalRoute,
                    )
                }
                val bottomAd = appFeedState.globalBottomAd
                if (showBottomAdBar && bottomAd != null) {
                    BottomCompactAdBar(
                        ad = bottomAd,
                        mediaUrl = appFeedState.resolveMediaUrl(bottomAd.mediaUrl),
                        onImpression = onAdImpression,
                        onOpenConfirmed = onAdOpenConfirmed,
                    )
                }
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
                onToggleAlarm = { leadStops -> onToggleBusAlarm(state.selectedBus, leadStops) },
                onOpenMapView = { onOpenApproachingBusMap(state.selectedBus) },
                onScheduleTomorrowAlert = {
                    val rid = state.selectedBus.routeId
                    val originId = state.corridors?.origin?.stopId ?: state.selectedOriginStop?.stopId
                    onDismissBusDetails()
                    onOpenScheduleBusAlert(rid, originId)
                },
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
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.cd_settings))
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
                text = stringResource(R.string.server_disconnected_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.server_disconnected_body),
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
                    Text(stringResource(R.string.btn_connecting), fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.btn_retry_connection), fontWeight = FontWeight.Bold)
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
                    Text(stringResource(R.string.btn_back_to_route_selection))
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
    onSelectOriginPlaceItem: (PlaceSearchItemDto) -> Unit = {},
    onSelectOriginPlace: (SelectedPlace) -> Unit = {},
    onDestQueryChanged: (String, Int) -> Unit,
    onSelectDestStop: (StopDto, Int) -> Unit,
    onSelectDestPlaceItem: (PlaceSearchItemDto, Int) -> Unit = { _, _ -> },
    onSelectDestPlace: (SelectedPlace, Int) -> Unit = { _, _ -> },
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
    onBackToHome: () -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current
    val activeField = state.activeSetupField

    when (activeField) {
        SetupField.START,
        SetupField.GPS_NEARBY -> {
            val showGps = activeField == SetupField.GPS_NEARBY ||
                (state.originInputQuery.isBlank() && state.originGpsStops.isNotEmpty())
            val listToShow = if (showGps && state.originInputQuery.isBlank()) {
                state.originGpsStops.ifEmpty { state.frequentOriginOptions }
            } else {
                state.originSearchResults
            }
            val isLoading = if (showGps && state.originInputQuery.isBlank()) {
                state.isFetchingGps
            } else {
                state.isOriginSearching
            }
            val title = if (showGps && state.originInputQuery.isBlank()) {
                stringResource(R.string.title_nearest_gps_stops)
            } else {
                stringResource(R.string.title_matching_start_stops)
            }
            val emptyText = stringResource(
                if (state.originInputQuery.isBlank()) R.string.empty_start_no_query
                else R.string.empty_start_no_match
            )
            BusStopPickerScreen(
                title = stringResource(R.string.picker_select_start_stop),
                query = state.originInputQuery,
                stopsToShow = listToShow,
                selectedStopId = state.selectedOriginStop?.stopId,
                isLoading = isLoading,
                sectionTitle = title,
                emptyText = emptyText,
                isFetchingGps = state.isFetchingGps,
                placeSuggestions = state.originPlaceResults,
                onSelectPlaceSuggestion = { item ->
                    onSelectOriginPlaceItem(item)
                    onSetActiveSetupField(null, 0)
                },
                onPickOnMap = { lat, lon, label ->
                    onSelectOriginPlace(SelectedPlace(label = label, lat = lat, lon = lon, kind = "map_pin"))
                    onSetActiveSetupField(null, 0)
                },
                onQueryChanged = onOriginQueryChanged,
                onSelectStop = { stop ->
                    onSelectOriginStop(stop)
                    onSetActiveSetupField(null, 0)
                },
                onFetchViaGps = onFetchViaGps,
                onBack = {
                    if (activeField == SetupField.GPS_NEARBY) {
                        onDismissOriginGpsResults()
                    } else {
                        onSetActiveSetupField(null, 0)
                    }
                },
            )
            return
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
            val listToShow = if (showReachable) {
                state.reachableDestStops
            } else if (activeDestQuery.isBlank()) {
                state.frequentDestOptions
            } else {
                state.destSearchResults
            }
            val isLoading = if (showReachable) state.isLoadingReachableDests else state.isDestSearching
            val title = if (showReachable) {
                stringResource(R.string.title_reachable_dests, listToShow.size)
            } else {
                stringResource(R.string.title_matching_dests)
            }
            val emptyText = stringResource(
                when {
                    activeDestQuery.isBlank() && state.selectedOriginStop != null ->
                        R.string.empty_dest_no_reachable
                    activeDestQuery.isBlank() -> R.string.empty_dest_type_above
                    else -> R.string.empty_dest_no_match
                }
            )
            BusStopPickerScreen(
                title = stringResource(R.string.picker_select_dest_stop),
                query = activeDestQuery,
                stopsToShow = listToShow,
                selectedStopId = activeSelectedDestId,
                isLoading = isLoading,
                sectionTitle = title,
                emptyText = emptyText,
                placeSuggestions = state.destPlaceResults,
                onSelectPlaceSuggestion = { item ->
                    onSelectDestPlaceItem(item, activeDestIdx)
                    onSetActiveSetupField(null, 0)
                },
                onPickOnMap = { lat, lon, label ->
                    onSelectDestPlace(SelectedPlace(label = label, lat = lat, lon = lon, kind = "map_pin"), activeDestIdx)
                    onSetActiveSetupField(null, 0)
                },
                onQueryChanged = { onDestQueryChanged(it, activeDestIdx) },
                onSelectStop = { stop ->
                    onSelectDestStop(stop, activeDestIdx)
                    onSetActiveSetupField(null, 0)
                },
                onBack = { onSetActiveSetupField(null, 0) },
            )
            return
        }

        null -> Unit
    }

    BackHandler {
        onBackToHome()
    }

    val hasAnyDest = state.destQuery.isNotBlank() || state.extraDestinations.any { it.query.isNotBlank() }
    val canSearchBuses = hasAnyDest &&
        (state.selectedOriginStop != null || state.selectedOriginPlace != null || state.gpsFix != null)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(onClick = onBackToHome) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                    )
                }
                AppIconBadge(size = 34.dp)
                Text(
                    text = stringResource(R.string.tile1_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.cd_settings))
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
                // Start stop selector + GPS quick button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TappableSelectorField(
                        value = state.originInputQuery,
                        placeholder = stringResource(R.string.placeholder_current_stop),
                        leadingIcon = Icons.Filled.DirectionsBus,
                        leadingTint = DeepGreenAccent,
                        onClick = { onSetActiveSetupField(SetupField.START, 0) },
                        onClear = if (state.originInputQuery.isNotEmpty()) {
                            { onOriginQueryChanged("") }
                        } else null,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onFetchViaGps) {
                        if (state.isFetchingGps) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.MyLocation,
                                contentDescription = stringResource(R.string.cd_nearest_gps),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                // Destination selector + Swap button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TappableSelectorField(
                        value = state.destQuery,
                        placeholder = stringResource(R.string.placeholder_dest_stop),
                        leadingIcon = Icons.Filled.Flag,
                        leadingTint = DeepOrchidAccent,
                        onClick = { onSetActiveSetupField(SetupField.DESTINATION, 0) },
                        onClear = if (state.destQuery.isNotEmpty()) {
                            { onDestQueryChanged("", 0) }
                        } else null,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.originInputQuery.isNotBlank() || state.destQuery.isNotBlank()) {
                        IconButton(onClick = onSwapOriginAndDestination) {
                            Icon(
                                imageVector = Icons.Filled.SwapVert,
                                contentDescription = stringResource(R.string.cd_swap_stops),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                // Extra destination selectors (shown only after user taps "+ Add multiple destinations")
                state.extraDestinations.forEachIndexed { extraIdx, extra ->
                    val destIdx = extraIdx + 1
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TappableSelectorField(
                            value = extra.query,
                            placeholder = stringResource(R.string.placeholder_extra_dest, destIdx + 1),
                            leadingIcon = Icons.Filled.Flag,
                            leadingTint = DeepTealAccent,
                            onClick = { onSetActiveSetupField(SetupField.DESTINATION, destIdx) },
                            onClear = if (extra.query.isNotEmpty()) {
                                { onDestQueryChanged("", destIdx) }
                            } else null,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onRemoveExtraDestination(extraIdx) }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_remove_dest))
                        }
                    }
                }

                if (state.extraDestinations.size < 4) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
                                    contentDescription = stringResource(R.string.btn_add_multiple_dests),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.btn_add_multiple_dests),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
                        text = stringResource(R.string.btn_show_approaching_buses),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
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

        run {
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
                            text = stringResource(R.string.header_frequent_routes),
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
                                    text = stringResource(R.string.empty_frequent_routes),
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
                        contentDescription = stringResource(R.string.cd_to),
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
                val alsoText = if (pair.extraDests.isNotEmpty()) {
                    stringResource(R.string.trip_also_prefix, pair.extraDests.joinToString(", ") { it.name })
                } else {
                    ""
                }
                val tripTypeText = when {
                    isReturnSuggestion -> stringResource(R.string.trip_suggested_return)
                    pair.count > 1 -> stringResource(R.string.trip_taken_count, pair.count)
                    else -> stringResource(R.string.trip_recent)
                }
                Text(
                    text = alsoText + tripTypeText,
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
                        contentDescription = stringResource(
                            if (pair.pinned) R.string.cd_unpin_route else R.string.cd_pin_route
                        ),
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
            contentDescription = stringResource(R.string.cd_heading_dir, direction.label),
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
internal fun StopGroupCard(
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
    val context = LocalContext.current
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
                    text = localizedTowardsLabel(context, stop.towardsLabel),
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
                stringResource(R.string.fmt_meters, distM.roundToInt())
            } else {
                stringResource(R.string.fmt_km, distM / 1000.0)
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
    onToggleMetroOverlay: () -> Unit,
    onBusClick: (ApproachingBusDto) -> Unit,
    onClearWatchedAlarm: () -> Unit,
    onStartJourney: (List<String>, StopDto?) -> Unit,
    onResumeJourney: () -> Unit,
    onSelectInterchangeVia: (StopDto) -> Unit = {},
    onOpenMetroLeg: (MetroStationDto, MetroStationDto) -> Unit = { _, _ -> },
) {
    val originDisplay = state.corridors?.origin?.name
        ?: state.selectedOriginStop?.name
        ?: stringResource(R.string.label_gps_stand)
    val allDestNames = buildList {
        if (state.destQuery.isNotBlank()) add(state.destQuery.trim())
        state.extraDestinations.forEach { if (it.query.isNotBlank()) add(it.query.trim()) }
    }.distinctBy { it.lowercase() }
    val isMultiDestination = allDestNames.size > 1
    val destDisplay = state.corridors?.destinationQuery?.ifBlank { null }
        ?: allDestNames.joinToString(", ").ifBlank { stringResource(R.string.label_destination) }
    var mapTicketDialogInfo by remember { mutableStateOf<TicketTripInfo?>(null) }
    var showMetroGuideSheet by remember { mutableStateOf(false) }

    mapTicketDialogInfo?.let { info ->
        WhatsAppTicketHelperDialog(
            tripInfo = info,
            onDismiss = { mapTicketDialogInfo = null },
        )
    }

    if (showMetroGuideSheet && state.corridors != null) {
        MetroGuideBottomSheet(
            corridors = state.corridors,
            onDismiss = { showMetroGuideSheet = false },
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
                                contentDescription = stringResource(R.string.cd_to),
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
                            contentDescription = stringResource(R.string.cd_refresh),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = onOpenSettings, modifier = Modifier.size(38.dp)) {
                        Icon(
                            Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.cd_settings),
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
                        label = stringResource(R.string.tab_road_view),
                        icon = Icons.Filled.Route,
                        selected = state.activeTrackViewMode == LiveTrackViewMode.ROAD,
                        onClick = { onSelectTrackViewMode(LiveTrackViewMode.ROAD) },
                        modifier = Modifier.weight(1f),
                    )
                    TrackViewModePill(
                        label = stringResource(R.string.tab_delhi_map),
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
                            text = stringResource(R.string.banner_reconnecting, state.lastUpdatedLabel),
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
                                        stringResource(R.string.banner_alarm_sent, alarm.routeNumber, alarm.vehicleId)
                                    } else {
                                        stringResource(R.string.banner_watching_bus, alarm.routeNumber, alarm.vehicleId)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = DeepInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = stringResource(R.string.btn_dismiss),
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
                                    text = stringResource(
                                        R.string.banner_live_journey,
                                        activeSession.route.routeNumber,
                                        activeSession.destinationName,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = DeepInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = stringResource(R.string.btn_open),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = DeepGreenAccent,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }

                // Compact Metro, Exit Gate & Last-Mile Feeder strip when available
                val currCorridors = state.corridors
                currCorridors?.autoDirectionSwitch?.let { sw ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SwapHoriz,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = sw.reason.ifBlank {
                                    "Switched to ${sw.selectedStopName} (${sw.distanceM}m away) for direct buses."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
                val originMetro = currCorridors?.originMetro
                val destMetro = currCorridors?.destMetro
                val firstFeeder = currCorridors?.destFeeders?.firstOrNull()
                    ?: currCorridors?.originFeeders?.firstOrNull()
                val hasMetroOrFeederGuide = originMetro != null || destMetro != null ||
                    currCorridors?.metroSuggestions?.isNotEmpty() == true ||
                    firstFeeder != null
                if (currCorridors != null && hasMetroOrFeederGuide && currCorridors.corridors.isNotEmpty()) {
                    val metroSummary = buildString {
                        when {
                            destMetro != null -> {
                                val gateTxt = destMetro.bestGate?.let { "${it.gateName} • ${it.distanceM?.toInt() ?: 0} m" }
                                    ?: "${destMetro.distanceM?.toInt() ?: 0} m"
                                append(stringResource(R.string.metro_nearby_dest, destMetro.name, gateTxt))
                            }
                            originMetro != null -> {
                                val gateTxt = originMetro.bestGate?.let { "${it.gateName} • ${it.distanceM?.toInt() ?: 0} m" }
                                    ?: "${originMetro.distanceM?.toInt() ?: 0} m"
                                append(stringResource(R.string.metro_nearby_origin, originMetro.name, gateTxt))
                            }
                            firstFeeder != null -> {
                                append(
                                    stringResource(
                                        R.string.feeders_banner_summary,
                                        firstFeeder.mode,
                                        firstFeeder.headwayMinutes,
                                    )
                                )
                            }
                            else -> append(stringResource(R.string.metro_routes_title))
                        }
                    }
                    Surface(
                        onClick = { showMetroGuideSheet = true },
                        color = BabyBlueIce.copy(alpha = 0.40f),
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
                                    Icons.Filled.DirectionsSubway,
                                    contentDescription = null,
                                    tint = DeepBlueAccent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = metroSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = DeepInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = stringResource(R.string.btn_open),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = DeepBlueAccent,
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
                                Text(stringResource(R.string.btn_change_stops))
                            }
                            Button(onClick = onRefreshNow) {
                                Text(stringResource(R.string.btn_retry))
                            }
                        }
                    }
                }
                state.corridors != null && state.corridors.corridors.isEmpty() -> {
                    NoDirectBusesContent(
                        originName = state.corridors.origin?.name ?: stringResource(R.string.this_stop),
                        destDisplay = destDisplay,
                        corridors = state.corridors,
                        onBackToSetup = onBackToSetup,
                        onSelectInterchangeVia = onSelectInterchangeVia,
                        onOpenMetroLeg = onOpenMetroLeg,
                    )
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
                            metroNetwork = state.metroNetwork,
                            showMetroOverlay = state.showMetroOverlayOnMap,
                            onToggleMetroOverlay = onToggleMetroOverlay,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoDirectBusesContent(
    originName: String,
    destDisplay: String,
    corridors: CorridorsResponse,
    onBackToSetup: () -> Unit,
    onSelectInterchangeVia: (StopDto) -> Unit = {},
    onOpenMetroLeg: (MetroStationDto, MetroStationDto) -> Unit = { _, _ -> },
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = corridors.fallbackNotice?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.no_direct_buses, originName, destDisplay),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onBackToSetup) {
                        Text(stringResource(R.string.btn_change_stops))
                    }
                }
            }
        }

        if (corridors.metroSuggestions.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.metro_routes_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(corridors.metroSuggestions) { suggestion ->
                MetroSuggestionCard(
                    suggestion = suggestion,
                    onClick = { onOpenMetroLeg(suggestion.entryStation, suggestion.exitStation) },
                )
            }
        }

        if (corridors.suggestedInterchanges.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.bus_interchanges_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = DeepTealAccent,
                )
            }
            items(corridors.suggestedInterchanges) { item ->
                Card(
                    onClick = { onSelectInterchangeVia(item.stop) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.bus_interchange_via,
                                item.stop.name,
                                item.leg1RouteNumbers.take(3).joinToString("/").ifBlank { "-" },
                                item.leg2RouteNumbers.take(3).joinToString("/").ifBlank { "-" },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${item.leg1DistanceKm} km + ${item.leg2DistanceKm} km • ${item.leg1LiveBuses + item.leg2LiveBuses} live buses  •  Tap to track Leg 1",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (corridors.destFeeders.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.feeders_dest_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = DeepPurpleAccent,
                )
            }
            items(corridors.destFeeders) { feeder ->
                LastMileFeederCard(feeder = feeder)
            }
        }

        if (corridors.originFeeders.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.feeders_origin_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = DeepPurpleAccent,
                )
            }
            items(corridors.originFeeders) { feeder ->
                LastMileFeederCard(feeder = feeder)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MetroGuideBottomSheet(
    corridors: CorridorsResponse,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DirectionsSubway,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.metro_guide_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }

            corridors.originMetro?.let { om ->
                item {
                    MetroStationInfoCard(
                        station = om,
                        badgeLabel = stringResource(
                            R.string.metro_nearby_origin,
                            om.name,
                            "${om.distanceM?.toInt() ?: 0} m",
                        ),
                    )
                }
            }

            corridors.destMetro?.let { dm ->
                item {
                    MetroStationInfoCard(
                        station = dm,
                        badgeLabel = stringResource(
                            R.string.metro_nearby_dest,
                            dm.name,
                            "${dm.distanceM?.toInt() ?: 0} m",
                        ),
                    )
                }
            }

            if (corridors.metroSuggestions.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.metro_routes_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                items(corridors.metroSuggestions) { suggestion ->
                    MetroSuggestionCard(suggestion = suggestion)
                }
            }

            if (corridors.destFeeders.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.feeders_dest_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = DeepPurpleAccent,
                    )
                }
                items(corridors.destFeeders) { feeder ->
                    LastMileFeederCard(feeder = feeder)
                }
            }

            if (corridors.originFeeders.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.feeders_origin_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = DeepPurpleAccent,
                    )
                }
                items(corridors.originFeeders) { feeder ->
                    LastMileFeederCard(feeder = feeder)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetroStationInfoCard(
    station: MetroStationDto,
    badgeLabel: String,
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = badgeLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                station.lines.forEach { ln ->
                    val lineColor = runCatching {
                        Color(android.graphics.Color.parseColor(ln.colorHex))
                    }.getOrElse { Color(0xFF0284C7) }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = lineColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, lineColor.copy(alpha = 0.55f)),
                    ) {
                        Text(
                            text = ln.name,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                if (station.stationType.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = station.stationType,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                if (station.wheelchairAccessible || station.liftCount > 0) {
                    val liftTxt = if (station.liftCount > 0) {
                        stringResource(R.string.metro_lifts_accessible, station.liftCount)
                    } else {
                        stringResource(R.string.metro_wheelchair_ok)
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = DeepGreenAccent.copy(alpha = 0.14f),
                    ) {
                        Text(
                            text = liftTxt,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = DeepGreenAccent,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            station.bestGate?.let { gate ->
                val detail = if (gate.landmark.isNotBlank()) {
                    "${gate.landmark} • ${gate.distanceM?.toInt() ?: 0} m"
                } else {
                    "${gate.distanceM?.toInt() ?: 0} m"
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DoorFront,
                        contentDescription = null,
                        tint = DeepGreenAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.metro_exit_gate, gate.gateName, detail),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun LastMileFeederCard(feeder: LastMileFeederDto) {
    Card(
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${feeder.mode} • ${feeder.hubName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Periwinkle.copy(alpha = 0.45f),
                ) {
                    Text(
                        text = "~${feeder.headwayMinutes} min",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = DeepInk,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = stringResource(
                    R.string.feeder_stand_dist,
                    feeder.nearestStopName,
                    feeder.distanceM.toInt(),
                ),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(
                    R.string.feeder_freq_hours,
                    feeder.headwayMinutes,
                    feeder.serviceHours,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (feeder.stopNames.size >= 2) {
                Text(
                    text = feeder.stopNames.take(5).joinToString(" → "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MetroSuggestionCard(
    suggestion: MetroSuggestionDto,
    onClick: (() -> Unit)? = null,
) {
    val cardModifier = Modifier.fillMaxWidth()
    val cardShape = RoundedCornerShape(16.dp)
    val cardBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${suggestion.entryStation.name} → ${suggestion.exitStation.name}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    suggestion.metroFareEstimate?.let { fare ->
                        if (fare.standardTokenInr > 0) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = "₹${fare.standardTokenInr}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.metro_est_total, suggestion.totalEstimatedMinutes),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            // Step 1: Walk or Bus to Entry Metro
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val originUsesBus = suggestion.kind == "bus_metro" || suggestion.kind == "bus_metro_bus"
                Icon(
                    imageVector = if (originUsesBus) Icons.Filled.DirectionsBus else Icons.Filled.DirectionsWalk,
                    contentDescription = null,
                    tint = DeepBlueAccent,
                    modifier = Modifier.size(16.dp),
                )
                val step1Text = if (!originUsesBus) {
                    stringResource(
                        R.string.metro_walk_to,
                        suggestion.walkToMetroM,
                        suggestion.entryStation.name,
                    )
                } else {
                    stringResource(
                        R.string.metro_bus_to,
                        suggestion.busRouteNumbers.take(3).joinToString("/").ifBlank { "-" },
                        suggestion.busDistanceKm.toString(),
                        suggestion.transferBusStop?.name ?: suggestion.entryStation.name,
                    )
                }
                Text(
                    text = step1Text,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            suggestion.entryFeeders.firstOrNull()?.let { f ->
                Text(
                    text = "Or ${f.mode} (~every ${f.headwayMinutes} min) near ${f.nearestStopName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = DeepPurpleAccent,
                )
            }

            suggestion.entryStation.bestGate?.let { gate ->
                val detail = if (gate.landmark.isNotBlank()) {
                    "${gate.landmark} • ${gate.distanceM?.toInt() ?: 0} m"
                } else {
                    "${gate.distanceM?.toInt() ?: 0} m"
                }
                Text(
                    text = stringResource(R.string.metro_entry_gate, gate.gateName, detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Step 2: Metro Line Legs
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                suggestion.metroLegs.forEach { leg ->
                    val lineColor = runCatching {
                        Color(android.graphics.Color.parseColor(leg.colorHex))
                    }.getOrElse { Color(0xFF0284C7) }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = lineColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, lineColor.copy(alpha = 0.6f)),
                    ) {
                        Text(
                            text = "${leg.lineName}: ${leg.fromStationName} → ${leg.toStationName} (${leg.stopsCount})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            // Optional Step 3: Onward Bus leg for metro_bus / bus_metro_bus
            if (suggestion.kind == "metro_bus" || suggestion.kind == "bus_metro_bus") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DirectionsBus,
                        contentDescription = null,
                        tint = DeepTealAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Then bus ${suggestion.exitBusRouteNumbers.take(3).joinToString("/").ifBlank { "-" }} (${suggestion.exitBusDistanceKm} km) from ${suggestion.exitBusStop?.name ?: suggestion.exitStation.name}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            suggestion.exitFeeders.firstOrNull()?.let { f ->
                Text(
                    text = "Last mile: ${f.mode} (~every ${f.headwayMinutes} min) near ${f.nearestStopName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = DeepPurpleAccent,
                )
            }

            // Best Exit Gate near destination
            suggestion.exitStation.bestGate?.let { gate ->
                val detail = if (gate.landmark.isNotBlank()) {
                    "${gate.landmark} • ${gate.distanceM?.toInt() ?: 0} m"
                } else {
                    "${gate.distanceM?.toInt() ?: 0} m"
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DoorFront,
                        contentDescription = null,
                        tint = DeepGreenAccent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.metro_exit_gate, gate.gateName, detail),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = DeepGreenAccent,
                    )
                }
            }
        }
    }
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = cardModifier,
            shape = cardShape,
            border = cardBorder,
        ) {
            content()
        }
    } else {
        Card(
            modifier = cardModifier,
            shape = cardShape,
            border = cardBorder,
        ) {
            content()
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
    val originName = corridors.origin?.name ?: stringResource(R.string.label_your_stop)
    var ticketDialogInfo by remember { mutableStateOf<TicketTripInfo?>(null) }

    ticketDialogInfo?.let { info ->
        WhatsAppTicketHelperDialog(
            tripInfo = info,
            onDismiss = { ticketDialogInfo = null },
        )
    }

    fun buildRoadTicketInfo(road: com.cityzip.live.model.RoadCorridorDto): TicketTripInfo {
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
                val etaText = chipEta?.let {
                    if (it == 0) stringResource(R.string.eta_due)
                    else stringResource(R.string.eta_min_short, it)
                } ?: "--"
                val prefix = stringResource(R.string.road_chip_prefix, idx + 1)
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
                        text = stringResource(R.string.btn_start_journey),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                Text(
                    text = stringResource(R.string.btn_start_journey_sub),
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
                        text = stringResource(R.string.btn_ticket),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = DeepGreenAccent,
                    )
                }
                Text(
                    text = stringResource(R.string.btn_whatsapp),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun BusDetailsSheetContent(
    bus: ApproachingBusDto,
    details: BusDetailsResponse?,
    originName: String,
    destName: String,
    isLoading: Boolean,
    error: String?,
    watchedAlarm: WatchedBusAlarm?,
    useExpectedBusLocation: Boolean,
    onToggleAlarm: (Int) -> Unit,
    onOpenMapView: (() -> Unit)? = null,
    onScheduleTomorrowAlert: (() -> Unit)? = null,
    showAlarmButton: Boolean = true,
    showEtaToStop: Boolean = true,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val stops = details?.stops.orEmpty()

    val busType = details?.vehicle?.busType?.ifBlank { bus.busType } ?: bus.busType
    val rawBusTypeLabel = details?.vehicle?.busTypeLabel?.ifBlank { bus.busTypeLabel } ?: bus.busTypeLabel
    val busTypeLabel = localizedBusTypeLabel(context, busType, rawBusTypeLabel)
    val drawableRes = busTypeDrawableRes(busType)

    val lastStopFull = details?.lastStopName?.ifBlank { bus.lastStopName }
        ?: bus.lastStopName.ifBlank { bus.headsign }
    val baseLastPingSec = details?.vehicle?.lastPingSec ?: bus.lastPingSec
    val isAc = details?.vehicle?.isAc ?: bus.isAc
    val rawFuelType = details?.vehicle?.fuelType?.ifBlank { bus.fuelType } ?: bus.fuelType
    val fuelType = localizedFuelLabel(context, rawFuelType)
    val acLabel = stringResource(if (isAc) R.string.ac_label else R.string.non_ac_label)
    val isWatched = watchedAlarm?.vehicleId == bus.vehicleId
    var showWhatsAppTicketDialog by remember { mutableStateOf(false) }
    var showAlertLeadDialog by remember { mutableStateOf(false) }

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
    val locationUpdatedText = formatLastUpdatedAgo(context, baseLastPingSec + elapsedSinceLoadSec)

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
    val originStopIndex = remember(stops) { stops.indexOfFirst { it.isOriginStop } }
    val stopsAway = remember(busHereIndex, originStopIndex) {
        if (busHereIndex >= 0 && originStopIndex >= busHereIndex) originStopIndex - busHereIndex else null
    }
    val isFarEnoughForAlert = remember(stopsAway, distKm, etaMin) {
        if (stopsAway != null) stopsAway > 1 else (distKm > 0.45 && etaMin > 2)
    }
    val alertLeadOptions = remember(stopsAway) {
        listOf(1, 2, 3).filter { stopsAway == null || it < stopsAway }
    }

    if (showAlertLeadDialog) {
        AlertDialog(
            onDismissRequest = { showAlertLeadDialog = false },
            title = { Text(stringResource(R.string.bus_alert_lead_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.bus_alert_lead_subtitle, originName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    alertLeadOptions.forEach { lead ->
                        Surface(
                            onClick = {
                                showAlertLeadDialog = false
                                onToggleAlarm(lead)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (lead == 1) {
                                        stringResource(R.string.bus_alert_lead_option_one)
                                    } else {
                                        stringResource(R.string.bus_alert_lead_option_many, lead)
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Icon(
                                    imageVector = Icons.Filled.NotificationsNone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAlertLeadDialog = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "compact_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Image(
                    painter = painterResource(id = drawableRes),
                    contentDescription = busTypeLabel,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 64.dp, height = 46.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when (busType) {
                                "blue_electric" -> ElectricAqua
                                "green_devi" -> Celadon
                                "orange_cluster" -> PinkOrchid
                                else -> SoftCyan
                            },
                        ) {
                            Text(
                                text = bus.routeNumber,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = DeepInk,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        Text(
                            text = "→ $lastStopFull",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = "$busTypeLabel • ${bus.vehicleId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isAc) SkyBlueLight else PinkOrchid,
                        ) {
                            Text(
                                text = acLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = DeepInk,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (rawFuelType.equals("Electric", ignoreCase = true)) Celadon else Periwinkle,
                        ) {
                            Text(
                                text = fuelType,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = DeepInk,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }

        item(key = "live_info") {
            // Hero ETA strip + concise live location + single-row action bar
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val enRoute = stringResource(R.string.label_en_route)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        if (showEtaToStop) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (etaMin == 0) {
                                        stringResource(R.string.arriving_now_short)
                                    } else {
                                        stringResource(R.string.eta_approx_min, etaMin)
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = DeepGreenAccent,
                                )
                                Text(
                                    text = stringResource(R.string.eta_clock_dist_fmt, arrivalClock, distKm.toString()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DirectionsBus,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = currentNearStop.ifBlank { enRoute },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            if (stopsAway != null) {
                                Text(
                                    text = stringResource(R.string.watch_stops_away, stopsAway),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Update,
                                    contentDescription = null,
                                    tint = DeepBlueAccent,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = locationUpdatedText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (showEtaToStop) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        InfoLineRow(
                            icon = Icons.Filled.DirectionsBus,
                            iconTint = MaterialTheme.colorScheme.primary,
                            label = stringResource(
                                if (useExpectedBusLocation) R.string.label_expected_near else R.string.label_last_seen_near
                            ),
                            value = currentNearStop.ifBlank { enRoute },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (onOpenMapView != null) {
                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenMapView()
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Map,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.btn_map_short),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        if (showAlarmButton && (isWatched || (isFarEnoughForAlert && alertLeadOptions.isNotEmpty()))) {
                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    if (isWatched) {
                                        onToggleAlarm(1)
                                    } else {
                                        showAlertLeadDialog = true
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isWatched) Celadon else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (isWatched) DeepGreenAccent else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isWatched) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
                                        contentDescription = null,
                                        tint = if (isWatched) DeepGreenAccent else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(
                                            if (isWatched) R.string.btn_alert_active_short else R.string.btn_alert_short
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isWatched) DeepInk else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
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
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ConfirmationNumber,
                                    contentDescription = null,
                                    tint = DeepGreenAccent,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.btn_ticket),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (onScheduleTomorrowAlert != null) {
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onScheduleTomorrowAlert()
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, DeepGreenAccent.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.NotificationsActive,
                                    contentDescription = null,
                                    tint = DeepGreenAccent,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.sched_alert_btn),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = DeepGreenAccent,
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "full_route_header") {
            Text(
                text = stringResource(R.string.header_full_route, (details?.totalStops ?: "...").toString()),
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

private fun formatLastUpdatedAgo(context: Context, seconds: Int): String {
    val safeSec = seconds.coerceAtLeast(0)
    return when {
        safeSec <= 5 -> context.getString(R.string.just_now)
        safeSec < 60 -> context.getString(R.string.sec_ago, safeSec)
        safeSec < 120 -> context.getString(R.string.one_min_ago)
        else -> context.getString(R.string.min_ago, safeSec / 60)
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
                stop.isCurrentStop -> stringResource(R.string.badge_bus_here)
                stop.isOriginStop -> stringResource(R.string.badge_your_stand)
                stop.isDestinationStop -> stringResource(R.string.badge_get_off)
                stop.isLastStop -> stringResource(R.string.badge_last_stop)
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
    CityZipTheme {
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
            onToggleBusAlarm = { _, _ -> },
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

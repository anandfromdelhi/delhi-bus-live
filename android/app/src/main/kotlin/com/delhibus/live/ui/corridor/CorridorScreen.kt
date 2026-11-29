package com.delhibus.live.ui.corridor

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delhibus.live.R
import com.delhibus.live.model.ApproachingBusDto
import com.delhibus.live.model.BusDetailsResponse
import com.delhibus.live.model.CorridorsResponse
import com.delhibus.live.model.RouteStopDetailDto
import com.delhibus.live.model.SampleCorridorData
import com.delhibus.live.model.SavedTripPair
import com.delhibus.live.model.StopDto
import com.delhibus.live.model.WatchedBusAlarm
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
import kotlinx.coroutines.launch

@Composable
fun CorridorRoute(viewModel: CorridorViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        viewModel.onLocationPermissionResult(ok)
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (state.hasLocationPermission) {
            viewModel.fetchViaGps(autoSelectIfEmpty = true)
        } else {
            val perms = buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.toTypedArray()
            permissionLauncher.launch(perms)
        }
    }

    when (state.step) {
        AppStep.ORIGIN_SETUP -> Unit
        AppStep.DESTINATION_SETUP -> BackHandler { viewModel.backToOriginStep() }
        AppStep.MAIN_TRACK -> BackHandler { viewModel.backToDestinationStep() }
    }

    CorridorScreen(
        state = state,
        onOriginQueryChanged = viewModel::onOriginQueryChanged,
        onSelectOriginStop = { stop -> viewModel.selectOriginStop(stop, advanceToDestination = true) },
        onNextToDestination = viewModel::goToDestinationStep,
        onBackToOrigin = viewModel::backToOriginStep,
        onFetchViaGps = {
            if (state.hasLocationPermission) {
                viewModel.fetchViaGps(autoSelectIfEmpty = false)
            } else {
                permissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    )
                )
            }
        },
        onDestQueryChanged = viewModel::onDestQueryChanged,
        onSelectDestStop = viewModel::selectDestStop,
        onLaunchTripPair = viewModel::launchTripPair,
        onTogglePinTrip = viewModel::togglePinTrip,
        onGoToMainScreen = viewModel::openMainScreen,
        onBackToSetup = viewModel::backToOriginStep,
        onSwitchRoad = viewModel::switchRoadSide,
        onRefreshNow = viewModel::refreshNow,
        onOpenSettings = { viewModel.setShowSettingsDialog(true) },
        onCloseSettings = { viewModel.setShowSettingsDialog(false) },
        onSaveServerUrl = viewModel::updateServerUrl,
        onBusClick = viewModel::onBusClicked,
        onDismissBusDetails = viewModel::onDismissBusDetails,
        onToggleBusAlarm = { bus ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            viewModel.toggleBusAlarm(bus)
        },
        onClearWatchedAlarm = viewModel::clearWatchedAlarm,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CorridorScreen(
    state: CorridorUiState,
    onOriginQueryChanged: (String) -> Unit,
    onSelectOriginStop: (StopDto) -> Unit,
    onNextToDestination: () -> Unit,
    onBackToOrigin: () -> Unit,
    onFetchViaGps: () -> Unit,
    onDestQueryChanged: (String) -> Unit,
    onSelectDestStop: (StopDto) -> Unit,
    onLaunchTripPair: (SavedTripPair) -> Unit,
    onTogglePinTrip: (SavedTripPair) -> Unit,
    onGoToMainScreen: () -> Unit,
    onBackToSetup: () -> Unit,
    onSwitchRoad: (StopDto) -> Unit,
    onRefreshNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseSettings: () -> Unit,
    onSaveServerUrl: (String) -> Unit,
    onBusClick: (ApproachingBusDto) -> Unit,
    onDismissBusDetails: () -> Unit,
    onToggleBusAlarm: (ApproachingBusDto) -> Unit,
    onClearWatchedAlarm: () -> Unit,
) {
    when (state.step) {
        AppStep.ORIGIN_SETUP -> {
            OriginSetupScreen(
                state = state,
                onOriginQueryChanged = onOriginQueryChanged,
                onSelectOriginStop = onSelectOriginStop,
                onFetchViaGps = onFetchViaGps,
                onLaunchTripPair = onLaunchTripPair,
                onTogglePinTrip = onTogglePinTrip,
                onNextToDestination = onNextToDestination,
                onOpenSettings = onOpenSettings,
            )
        }
        AppStep.DESTINATION_SETUP -> {
            DestinationSetupScreen(
                state = state,
                onDestQueryChanged = onDestQueryChanged,
                onSelectDestStop = onSelectDestStop,
                onBackToOrigin = onBackToOrigin,
                onGoToMainScreen = onGoToMainScreen,
                onOpenSettings = onOpenSettings,
            )
        }
        AppStep.MAIN_TRACK -> {
            MainTrackScreen(
                state = state,
                onBackToSetup = onBackToSetup,
                onSwitchRoad = onSwitchRoad,
                onRefreshNow = onRefreshNow,
                onOpenSettings = onOpenSettings,
                onBusClick = onBusClick,
                onClearWatchedAlarm = onClearWatchedAlarm,
            )
        }
    }

    if (state.selectedBus != null) {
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

    if (state.showSettingsDialog) {
        SettingsDialog(
            currentUrl = state.serverUrl,
            onDismiss = onCloseSettings,
            onSave = onSaveServerUrl,
        )
    }
}

@Composable
private fun OriginSetupScreen(
    state: CorridorUiState,
    onOriginQueryChanged: (String) -> Unit,
    onSelectOriginStop: (StopDto) -> Unit,
    onFetchViaGps: () -> Unit,
    onLaunchTripPair: (SavedTripPair) -> Unit,
    onTogglePinTrip: (SavedTripPair) -> Unit,
    onNextToDestination: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val haptic = LocalHapticFeedback.current
    val originList = if (state.originInputQuery.isNotBlank() && state.originSearchResults.isNotEmpty()) {
        state.originSearchResults
    } else {
        state.originGpsStops
    }
    val canProceed = state.selectedOriginStop != null || state.gpsFix != null

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Step 1 of 2 • Current Bus Stop",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Filled.Menu, contentDescription = "Settings")
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNextToDestination()
                    },
                    enabled = canProceed,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDark) SkyBlueLight else MaterialTheme.colorScheme.primary,
                        contentColor = if (isDark) DeepInk else Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .height(52.dp),
                ) {
                    Text(
                        text = "Next: Choose Destination",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 1-Tap Reverse & Saved Quick Trips strip
            if (state.reverseLastTrip != null || state.quickTrips.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    state.reverseLastTrip?.let { rev ->
                        item(key = "reverse_last") {
                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onLaunchTripPair(rev)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = ElectricAqua,
                                border = BorderStroke(1.dp, DeepTealAccent.copy(alpha = 0.45f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.SwapVert,
                                        contentDescription = "Reverse trip",
                                        tint = DeepInk,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = "Return: ${rev.origin.name} → ${rev.dest.name}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = DeepInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    items(state.quickTrips, key = { "trip_${it.origin.name}_${it.dest.name}" }) { pair ->
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onLaunchTripPair(pair)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (pair.pinned) Celadon else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "${pair.origin.name} → ${pair.dest.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (pair.pinned) DeepInk else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    imageVector = if (pair.pinned) Icons.Filled.Star else Icons.Filled.StarBorder,
                                    contentDescription = "Pin trip",
                                    tint = if (pair.pinned) DeepGreenAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { onTogglePinTrip(pair) },
                                )
                            }
                        }
                    }
                }
            }

            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isDark) Periwinkle.copy(alpha = 0.14f) else BabyBlueIce.copy(alpha = 0.22f),
                ),
                border = BorderStroke(1.dp, Periwinkle.copy(alpha = 0.65f)),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "WHERE ARE YOU BOARDING?",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onFetchViaGps()
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            if (state.isFetchingGps) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.MyLocation, contentDescription = null, modifier = Modifier.size(15.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Fetch via GPS", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    }

                    OutlinedTextField(
                        value = state.originInputQuery,
                        onValueChange = onOriginQueryChanged,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        placeholder = { Text("Type bus stop name or tap Fetch via GPS") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.originInputQuery.isNotEmpty()) {
                                IconButton(onClick = { onOriginQueryChanged("") }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear")
                                }
                            }
                        },
                    )

                    if (state.frequentOriginOptions.isNotEmpty()) {
                        Text(
                            text = "Frequent stands:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FrequentStopChipsRow(
                            stops = state.frequentOriginOptions,
                            selectedStopId = state.selectedOriginStop?.stopId,
                            accentBg = BabyBlueIce.copy(alpha = 0.35f),
                            onSelect = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectOriginStop(it)
                            },
                        )
                    }

                    if (state.selectedOriginStop != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Celadon,
                            border = BorderStroke(1.dp, DeepGreenAccent.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = DeepGreenAccent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = state.selectedOriginStop.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = DeepInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (state.selectedOriginStop.towardsLabel.isNotBlank()) {
                                        Text(
                                            text = state.selectedOriginStop.towardsLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DeepInk.copy(alpha = 0.78f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.errorMessage != null) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Text(
                        text = if (state.originSearchResults.isNotEmpty()) {
                            "Matching bus stands:"
                        } else {
                            "Nearby bus stands (GPS):"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (originList.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Tap 'Fetch via GPS' or type your bus stand name above.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(originList, key = { "orig_${it.stopId}" }) { stop ->
                                StopOptionRow(
                                    stop = stop,
                                    selected = state.selectedOriginStop?.stopId == stop.stopId,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectOriginStop(stop)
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
private fun DestinationSetupScreen(
    state: CorridorUiState,
    onDestQueryChanged: (String) -> Unit,
    onSelectDestStop: (StopDto) -> Unit,
    onBackToOrigin: () -> Unit,
    onGoToMainScreen: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val haptic = LocalHapticFeedback.current
    val showingDestSearch = state.isDestTypingActive && state.destSearchResults.isNotEmpty()
    val destList = if (showingDestSearch) state.destSearchResults else state.nearbyDestStops
    val canProceed = state.destQuery.isNotBlank()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        topBar = {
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
                            text = "Step 2 of 2 • Destination",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "From: ${state.selectedOriginStop?.name ?: "GPS Location"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Filled.Menu, contentDescription = "Settings")
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onGoToMainScreen()
                    },
                    enabled = canProceed,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDark) SkyBlueLight else MaterialTheme.colorScheme.primary,
                        contentColor = if (isDark) DeepInk else Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .height(52.dp),
                ) {
                    Text(
                        text = "Show Approaching Buses",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                }
            }
        },
    ) { innerPadding ->
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isDark) PinkOrchid.copy(alpha = 0.12f) else PinkOrchid.copy(alpha = 0.22f),
            ),
            border = BorderStroke(1.dp, PinkOrchid.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "WHERE DO YOU WANT TO GO?",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isDark) PinkOrchid else DeepOrchidAccent,
                )

                OutlinedTextField(
                    value = state.destQuery,
                    onValueChange = onDestQueryChanged,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    placeholder = { Text("Type destination bus stop (e.g. Kashmere Gate)") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.destQuery.isNotEmpty()) {
                            IconButton(onClick = { onDestQueryChanged("") }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear")
                            }
                        }
                    },
                )

                if (state.frequentDestOptions.isNotEmpty()) {
                    Text(
                        text = "Frequent destinations:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FrequentStopChipsRow(
                        stops = state.frequentDestOptions,
                        selectedStopId = state.selectedDestStop?.stopId,
                        accentBg = PinkOrchid.copy(alpha = 0.35f),
                        onSelect = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectDestStop(it)
                        },
                    )
                }

                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Text(
                    text = if (showingDestSearch) {
                        "Matching destinations:"
                    } else {
                        "Nearby stops (nearest to furthest in all directions):"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (destList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Type a destination stop name above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(destList, key = { "dest_${it.stopId}" }) { stop ->
                            StopOptionRow(
                                stop = stop,
                                selected = state.selectedDestStop?.stopId == stop.stopId,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectDestStop(stop)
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
private fun FrequentStopChipsRow(
    stops: List<StopDto>,
    selectedStopId: String?,
    accentBg: Color,
    onSelect: (StopDto) -> Unit,
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(stops, key = { "freq_${it.stopId}_${it.name}" }) { stop ->
            val selected = selectedStopId == stop.stopId
            Surface(
                onClick = { onSelect(stop) },
                shape = RoundedCornerShape(10.dp),
                color = if (selected) SoftCyan else accentBg,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stop.name,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stop.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
                    String.format(java.util.Locale.US, "%.1f km", distM / 1000.0)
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
                            Icons.Filled.Menu,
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
) {
    val roads = corridors.corridors
    val originName = corridors.origin?.name ?: "Your Stop"
    val alternates = corridors.alternateOrigins
    val onSwitchAction = {
        alternates.firstOrNull()?.let { onSwitchRoad(it) }
        Unit
    }

    if (roads.size == 1) {
        VerticalRoadLane(
            corridor = roads.first(),
            originName = originName,
            hasAlternateOrigin = alternates.isNotEmpty(),
            watchedVehicleId = watchedVehicleId,
            onSwitchRoad = onSwitchAction,
            onBusClick = onBusClick,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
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
    val listState = rememberLazyListState()

    LaunchedEffect(stops) {
        val focusIdx = stops.indexOfFirst { it.isCurrentStop }
            .takeIf { it >= 0 }
            ?: stops.indexOfFirst { it.isOriginStop }.coerceAtLeast(0)
        if (focusIdx > 1) {
            listState.scrollToItem((focusIdx - 2).coerceAtLeast(0))
        }
    }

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
    val isAc = details?.vehicle?.isAc ?: bus.isAc
    val fuelType = details?.vehicle?.fuelType?.ifBlank { bus.fuelType } ?: bus.fuelType
    val acLabel = if (isAc) "AC" else "Non-AC"
    val isWatched = watchedAlarm?.vehicleId == bus.vehicleId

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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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

        Text(
            text = "Full Route (${details?.totalStops ?: "..."} stops)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )

        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            error != null -> {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp),
                ) {
                    items(stops, key = { "${it.sequence}_${it.stopId}" }) { stop ->
                        RouteStopTimelineRow(stop = stop)
                    }
                }
            }
        }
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

@Composable
private fun SettingsDialog(
    currentUrl: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draftUrl by remember(currentUrl) { mutableStateOf(currentUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Backend Server URL",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedTextField(
                    value = draftUrl,
                    onValueChange = { draftUrl = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(draftUrl) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Preview(showBackground = true, widthDp = 390, heightDp = 820)
@Composable
private fun SetupScreenPreview() {
    DelhiBusLiveTheme {
        CorridorScreen(
            state = CorridorUiState(
                step = AppStep.ORIGIN_SETUP,
                selectedOriginStop = SampleCorridorData.previewResponse.origin,
                originGpsStops = listOfNotNull(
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
            onNextToDestination = {},
            onBackToOrigin = {},
            onFetchViaGps = {},
            onDestQueryChanged = {},
            onSelectDestStop = {},
            onLaunchTripPair = {},
            onTogglePinTrip = {},
            onGoToMainScreen = {},
            onBackToSetup = {},
            onSwitchRoad = {},
            onRefreshNow = {},
            onOpenSettings = {},
            onCloseSettings = {},
            onSaveServerUrl = {},
            onBusClick = {},
            onDismissBusDetails = {},
            onToggleBusAlarm = {},
            onClearWatchedAlarm = {},
        )
    }
}

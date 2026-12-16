package com.cityzip.live.ui.journey

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AddAlert
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.LocalTaxi
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TwoWheeler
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.cityzip.live.R
import com.cityzip.live.location.LocationHelper
import com.cityzip.live.localizedFormatDistance
import com.cityzip.live.localizedTowardsLabel
import com.cityzip.live.model.JourneyPositionSource
import com.cityzip.live.model.JourneyRouteOptionDto
import com.cityzip.live.model.JourneyStopDto
import com.cityzip.live.model.JourneySummaryData
import com.cityzip.live.model.LiveTrackViewMode
import com.cityzip.live.model.MetroGateDto
import com.cityzip.live.model.RouteStopDetailDto
import com.cityzip.live.model.StopDto
import com.cityzip.live.model.StopEndContextResponse
import com.cityzip.live.model.TransitMode
import com.cityzip.live.notifications.ActiveJourneySession
import com.cityzip.live.ui.corridor.TicketTripInfo
import com.cityzip.live.ui.corridor.WhatsAppTicketHelperDialog
import com.cityzip.live.ui.theme.Celadon
import com.cityzip.live.ui.theme.DeepBlueAccent
import com.cityzip.live.ui.theme.DeepGreenAccent
import com.cityzip.live.ui.theme.DeepInk
import com.cityzip.live.ui.theme.DeepOrchidAccent
import com.cityzip.live.ui.theme.DeepTealAccent
import com.cityzip.live.ui.theme.PinkOrchid
import com.cityzip.live.ui.theme.SkyBlueLight
import com.cityzip.live.ui.theme.SoftCyan
import kotlin.math.ceil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JourneyTrackScreen(
    routeOptions: List<JourneyRouteOptionDto>,
    selectedRouteId: String?,
    isLoading: Boolean,
    error: String?,
    session: ActiveJourneySession?,
    destPreAlertEnabled: Boolean = false,
    defaultTrackViewMode: LiveTrackViewMode = LiveTrackViewMode.ROAD,
    defaultDelhiMap3dNav: Boolean = true,
    isChangeStopSheetOpen: Boolean = false,
    changeStopQuery: String = "",
    changeStopSearchResults: List<StopDto> = emptyList(),
    isSearchingChangeStops: Boolean = false,
    currentRouteFullStops: List<RouteStopDetailDto> = emptyList(),
    reachableStopsFromCurrent: List<StopDto> = emptyList(),
    isLoadingChangeStopOptions: Boolean = false,
    isUpdatingJourneyRoute: Boolean = false,
    changeStopError: String? = null,
    onSelectRouteOption: (JourneyRouteOptionDto) -> Unit,
    onToggleDestPreAlert: (Boolean) -> Unit = {},
    onToggleCustomStopAlert: (Int) -> Unit = {},
    onOpenChangeLastStop: () -> Unit = {},
    onDismissChangeLastStop: () -> Unit = {},
    onChangeStopQueryChanged: (String) -> Unit = {},
    onSelectNewLastStop: (StopDto) -> Unit = {},
    onToggleFloatingBubblePref: (Boolean) -> Unit = {},
    onConfirmArrival: () -> Unit = {},
    onDismissArrivalPrompt: () -> Unit = {},
    onBackToTracker: () -> Unit = {},
    onEndJourney: () -> Unit,
    onToggleGpsPause: () -> Unit = {},
) {
    var showEndConfirmDialog by remember { mutableStateOf(false) }
    var showTicketDialog by remember { mutableStateOf(false) }
    var showAddAlertDialog by remember { mutableStateOf(false) }
    var journeyViewMode by remember(defaultTrackViewMode) { mutableStateOf(defaultTrackViewMode) }
    var is3dNavigation by remember(defaultDelhiMap3dNav) { mutableStateOf(defaultDelhiMap3dNav) }

    BackHandler {
        onBackToTracker()
    }

    val context = LocalContext.current
    val activeRoute = session?.route ?: routeOptions.firstOrNull { it.routeId == selectedRouteId }
        ?: routeOptions.firstOrNull()
    val estimate = session?.estimate
    val isLost = estimate?.isPositionLost == true
    val isAlertAdded = session?.destPreAlertEnabled ?: destPreAlertEnabled
    val customAlertIndices = session?.customAlertStopIndices.orEmpty()
    val destinationLabel = session?.destinationName?.takeIf { it.isNotBlank() }
        ?: activeRoute?.stops?.lastOrNull()?.name
        ?: stringResource(R.string.label_destination)

    if (showTicketDialog) {
        WhatsAppTicketHelperDialog(
            tripInfo = TicketTripInfo(
                routeNumber = activeRoute?.routeNumber,
                originName = session?.originName.orEmpty(),
                destinationName = session?.destinationName.orEmpty(),
            ),
            onDismiss = { showTicketDialog = false },
        )
    }

    if (showAddAlertDialog && activeRoute != null) {
        AddDestinationAlertDialog(
            destinationName = destinationLabel,
            onConfirm = {
                onToggleDestPreAlert(true)
                showAddAlertDialog = false
            },
            onDismiss = { showAddAlertDialog = false },
        )
    }

    if (showEndConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showEndConfirmDialog = false },
            title = { Text(stringResource(R.string.dialog_end_journey_title)) },
            text = { Text(stringResource(R.string.dialog_end_journey_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showEndConfirmDialog = false
                        onEndJourney()
                    }
                ) {
                    Text(stringResource(R.string.btn_end_journey))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndConfirmDialog = false }) {
                    Text(stringResource(R.string.btn_continue))
                }
            },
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
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Celadon,
                        ) {
                            Text(
                                text = activeRoute?.routeNumber?.ifBlank { stringResource(R.string.map_pin_bus) }
                                    ?: stringResource(R.string.map_pin_bus),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = DeepInk,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.label_live_journey),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.clickable(enabled = activeRoute != null) {
                                    onOpenChangeLastStop()
                                },
                            ) {
                                Text(
                                    text = "${session?.originName ?: stringResource(R.string.label_start)} → ${session?.destinationName ?: stringResource(R.string.label_destination)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (activeRoute != null) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = stringResource(R.string.btn_change_last_stop),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                            if (estimate != null && activeRoute != null) {
                                val minsLeft = ceil(estimate.etaToDestSec / 60.0)
                                    .toInt()
                                    .coerceAtLeast(if (estimate.stopsLeftToDestination == 0) 0 else 1)
                                Text(
                                    text = stringResource(
                                        R.string.journey_status_summary,
                                        estimate.stopsLeftToDestination,
                                        minsLeft,
                                        localizedFormatDistance(context, estimate.distToDestM),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isLost) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        DeepGreenAccent
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(
                        onClick = { showEndConfirmDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.btn_end_journey),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                // Clean secondary quick-controls row (GPS/Cell mode + Floating alerts)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (session?.transitMode == TransitMode.BUS) {
                        val gpsPaused = session.isGpsPausedForCellOnly
                        Surface(
                            onClick = onToggleGpsPause,
                            shape = RoundedCornerShape(10.dp),
                            color = if (gpsPaused) Celadon else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (gpsPaused) DeepGreenAccent else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CellTower,
                                    contentDescription = null,
                                    tint = if (gpsPaused) DeepInk else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = stringResource(
                                        if (gpsPaused) R.string.btn_cell_only_mode else R.string.btn_gps_active_mode
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (gpsPaused) DeepInk else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    FloatingBubbleToggleChip(
                        onPreferenceChanged = onToggleFloatingBubblePref,
                    )
                }

                if (routeOptions.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(routeOptions, key = { it.routeId }) { option ->
                            val selected = option.routeId == activeRoute?.routeId
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectRouteOption(option) },
                                label = {
                                    Text(
                                        text = stringResource(R.string.chip_bus_route, option.routeNumber),
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    )
                                },
                            )
                        }
                    }
                }

                if (estimate != null && estimate.isPositionLost && activeRoute != null) {
                    JourneySignalNeededBar(
                        stopsLeft = estimate.stopsLeftToDestination,
                        etaDestSec = estimate.etaToDestSec,
                        distToDestM = estimate.distToDestM,
                    )
                }

                if (activeRoute != null) {
                    Surface(
                        color = SoftCyan.copy(alpha = 0.24f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(
                                onClick = { showTicketDialog = true },
                                shape = RoundedCornerShape(8.dp),
                                color = Celadon,
                                border = BorderStroke(1.dp, DeepGreenAccent.copy(alpha = 0.45f)),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ConfirmationNumber,
                                        contentDescription = null,
                                        tint = DeepInk,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.btn_buy_ticket),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = DeepInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Surface(
                                onClick = {
                                    if (isAlertAdded) {
                                        onToggleDestPreAlert(false)
                                    } else {
                                        showAddAlertDialog = true
                                    }
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = if (isAlertAdded) {
                                    SkyBlueLight
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (isAlertAdded) {
                                        DeepBlueAccent.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isAlertAdded) Icons.Filled.NotificationsOff else Icons.Filled.AddAlert,
                                        contentDescription = null,
                                        tint = if (isAlertAdded) DeepInk else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(
                                            if (isAlertAdded) R.string.btn_remove_alert else R.string.btn_add_alert
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (isAlertAdded) DeepInk else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Surface(
                                onClick = onOpenChangeLastStop,
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.EditLocationAlt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.btn_change_last_stop),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                if (session?.arrivalPromptPending == true) {
                    ArrivalConfirmBanner(
                        destinationName = session.destinationName,
                        onConfirmArrival = onConfirmArrival,
                        onKeepTracking = onDismissArrivalPrompt,
                    )
                } else if (session?.isOneStopDestinationBannerActive == true && estimate != null) {
                    FlashingDestinationBanner(
                        destName = session.destinationName,
                        minutesLeft = ceil(estimate.etaToDestSec / 60.0).toInt().coerceAtLeast(1),
                        distLeftM = estimate.distToDestM,
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
        ) {
            when {
                isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.loading_journey_stops),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                error != null && activeRoute == null -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onBackToTracker) {
                            Text(stringResource(R.string.btn_back_to_tracker))
                        }
                    }
                }
                activeRoute != null -> {
                    val stops = activeRoute.stops
                    val currentIdx = estimate?.currentStopIndex ?: 0
                    val nextIdx = estimate?.nextStopIndex ?: 1.coerceAtMost(stops.lastIndex)

                    if (journeyViewMode == LiveTrackViewMode.MAP) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            DelhiJourneyMapView(
                                route = activeRoute,
                                estimate = estimate,
                                is3dNavigation = is3dNavigation,
                                recenterButtonBottomPadding = 76.dp,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(if (isLost) 0.32f else 1f),
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 16.dp, bottom = 42.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                val gpsSpeedMps = if (
                                    is3dNavigation &&
                                    estimate?.source == JourneyPositionSource.GPS
                                ) {
                                    estimate.gpsSpeedMps
                                } else {
                                    null
                                }
                                if (gpsSpeedMps != null) {
                                    val speedKmhText = kotlin.math.round(gpsSpeedMps * 3.6f).toInt().toString()
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        shadowElevation = 4.dp,
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Text(
                                                text = speedKmhText,
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = stringResource(R.string.speedometer_unit_kmh),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                Surface(
                                    onClick = { is3dNavigation = !is3dNavigation },
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (is3dNavigation) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (is3dNavigation) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                    shadowElevation = 4.dp,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Navigation,
                                            contentDescription = null,
                                            tint = if (is3dNavigation) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.btn_3d_navigation),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = if (is3dNavigation) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                            if (isLost) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)),
                                )
                            }
                        }
                    } else {
                        val listState = rememberLazyListState()

                        // Keep current position near the top of the visible track (previous stops above, upcoming below)
                        LaunchedEffect(currentIdx) {
                            listState.animateScrollToItem(index = currentIdx.coerceIn(0, (stops.size - 1).coerceAtLeast(0)))
                        }

                        val segStartM = stops.getOrNull(currentIdx)?.distanceFromOriginM ?: 0.0
                        val segEndM = stops.getOrNull(nextIdx)?.distanceFromOriginM ?: segStartM
                        val segFraction = if (segEndM > segStartM && estimate != null) {
                            ((estimate.estimatedDistM - segStartM) / (segEndM - segStartM))
                                .toFloat()
                                .coerceIn(0f, 1f)
                        } else {
                            0f
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(if (isLost) 0.32f else 1f),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 14.dp,
                                bottom = 84.dp,
                            ),
                        ) {
                            itemsIndexed(stops, key = { idx, stop -> "${idx}_${stop.stopId}" }) { idx, stop ->
                                val isPrevious = idx < currentIdx
                                val isCurrent = idx == currentIdx
                                val isDestination = idx == stops.lastIndex

                                JourneyStopTrackRow(
                                    stop = stop,
                                    isPrevious = isPrevious,
                                    isCurrent = isCurrent,
                                    isDestination = isDestination,
                                    isLastRow = idx == stops.lastIndex,
                                    segmentProgressFraction = if (isCurrent) segFraction else 0f,
                                    nextStopEtaSec = if (isCurrent) estimate?.etaToNextStopSec else null,
                                    nextStopDistM = if (isCurrent) estimate?.distToNextStopM else null,
                                    source = estimate?.source ?: JourneyPositionSource.UNAVAILABLE,
                                    hasCustomAlert = idx in customAlertIndices,
                                    onToggleAlert = if (!isPrevious && !isCurrent) {
                                        { onToggleCustomStopAlert(idx) }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }

                    val showingMap = journeyViewMode == LiveTrackViewMode.MAP
                    Surface(
                        onClick = {
                            if (showingMap) {
                                is3dNavigation = false
                                journeyViewMode = LiveTrackViewMode.ROAD
                            } else {
                                journeyViewMode = LiveTrackViewMode.MAP
                            }
                        },
                        shape = RoundedCornerShape(24.dp),
                        color = Celadon,
                        border = BorderStroke(1.dp, DeepGreenAccent.copy(alpha = 0.55f)),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 16.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (showingMap) Icons.Filled.Route else Icons.Filled.Map,
                                contentDescription = null,
                                tint = DeepInk,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(
                                    if (showingMap) R.string.btn_track_view else R.string.btn_map_view
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = DeepInk,
                            )
                        }
                    }
                }
            }
        }
    }

    if (isChangeStopSheetOpen && activeRoute != null) {
        val currentIdx = (estimate?.currentStopIndex ?: 0)
            .coerceIn(0, (activeRoute.stops.size - 1).coerceAtLeast(0))
        val currentStop = activeRoute.stops.getOrNull(currentIdx) ?: activeRoute.stops.firstOrNull()
        Dialog(
            onDismissRequest = { if (!isUpdatingJourneyRoute) onDismissChangeLastStop() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            ChangeLastStopPickerScreen(
                routeNumber = activeRoute.routeNumber,
                currentStopName = currentStop?.name ?: session?.originName.orEmpty(),
                currentStopId = currentStop?.stopId.orEmpty(),
                currentDestStopId = activeRoute.stops.lastOrNull()?.stopId.orEmpty(),
                currentIdx = currentIdx,
                activeRouteStops = activeRoute.stops,
                currentRouteFullStops = currentRouteFullStops,
                reachableStopsFromCurrent = reachableStopsFromCurrent,
                query = changeStopQuery,
                searchResults = changeStopSearchResults,
                isSearching = isSearchingChangeStops,
                isLoadingOptions = isLoadingChangeStopOptions,
                isUpdating = isUpdatingJourneyRoute,
                error = changeStopError,
                onQueryChanged = onChangeStopQueryChanged,
                onSelectStop = onSelectNewLastStop,
                onBack = { if (!isUpdatingJourneyRoute) onDismissChangeLastStop() },
            )
        }
    }
}

@Composable
private fun ChangeLastStopPickerScreen(
    routeNumber: String,
    currentStopName: String,
    currentStopId: String,
    currentDestStopId: String,
    currentIdx: Int,
    activeRouteStops: List<JourneyStopDto>,
    currentRouteFullStops: List<RouteStopDetailDto>,
    reachableStopsFromCurrent: List<StopDto>,
    query: String,
    searchResults: List<StopDto>,
    isSearching: Boolean,
    isLoadingOptions: Boolean,
    isUpdating: Boolean,
    error: String?,
    onQueryChanged: (String) -> Unit,
    onSelectStop: (StopDto) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val sameRouteStops: List<StopDto> = remember(
        currentRouteFullStops,
        activeRouteStops,
        currentStopId,
        currentIdx,
    ) {
        if (currentRouteFullStops.isNotEmpty()) {
            val curFullIdx = currentRouteFullStops.indexOfFirst { it.isOriginStop || it.stopId == currentStopId }
            val startIdx = if (curFullIdx >= 0) curFullIdx + 1 else 0
            currentRouteFullStops
                .drop(startIdx)
                .filter { it.stopId != currentStopId }
                .map { StopDto(stopId = it.stopId, name = it.name, lat = 0.0, lon = 0.0) }
        } else {
            activeRouteStops
                .drop(currentIdx + 1)
                .map { StopDto(stopId = it.stopId, name = it.name, lat = it.lat, lon = it.lon) }
        }
    }
    val sameRouteStopIds = remember(sameRouteStops) { sameRouteStops.mapTo(HashSet()) { it.stopId } }
    val otherReachableStops = remember(reachableStopsFromCurrent, sameRouteStopIds, currentStopId) {
        reachableStopsFromCurrent
            .filter { it.stopId != currentStopId && it.stopId !in sameRouteStopIds }
            .sortedBy { it.name.lowercase() }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = {
                        focusManager.clearFocus()
                        onBack()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.dialog_change_last_stop_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = stringResource(R.string.dialog_change_last_stop_sub, currentStopName, routeNumber),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChanged,
                    enabled = !isUpdating,
                    placeholder = { Text(stringResource(R.string.hint_search_new_last_stop)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChanged("") }) {
                                Icon(Icons.Filled.Close, contentDescription = null)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .focusRequester(focusRequester),
                )
                if (isLoadingOptions || isSearching || isUpdating) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!error.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (query.isNotBlank()) {
                    val filteredSearch = searchResults.filter { it.stopId != currentStopId }
                    if (!isSearching && filteredSearch.isEmpty()) {
                        item(key = "no_search_match") {
                            Text(
                                text = stringResource(R.string.empty_no_stops_found),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 16.dp),
                            )
                        }
                    } else {
                        items(filteredSearch, key = { "srch_${it.stopId}" }) { stop ->
                            ChangeLastStopOptionRow(
                                stop = stop,
                                subtitle = localizedTowardsLabel(context, stop.towardsLabel),
                                isCurrentDest = stop.stopId == currentDestStopId,
                                enabled = !isUpdating,
                                onClick = {
                                    focusManager.clearFocus()
                                    onSelectStop(stop)
                                },
                            )
                        }
                    }
                } else {
                    if (sameRouteStops.isNotEmpty()) {
                        item(key = "hdr_same_route") {
                            Text(
                                text = stringResource(R.string.section_stops_on_route, routeNumber),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = DeepGreenAccent,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                            )
                        }
                        itemsIndexed(sameRouteStops, key = { idx, stop -> "same_${idx}_${stop.stopId}" }) { idx, stop ->
                            ChangeLastStopOptionRow(
                                stop = stop.copy(name = "${idx + 1}. ${stop.name}"),
                                subtitle = "",
                                isCurrentDest = stop.stopId == currentDestStopId,
                                enabled = !isUpdating,
                                onClick = {
                                    focusManager.clearFocus()
                                    onSelectStop(stop)
                                },
                            )
                        }
                    }
                    if (otherReachableStops.isNotEmpty()) {
                        item(key = "hdr_other_routes") {
                            Text(
                                text = stringResource(R.string.section_other_reachable_stops),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                        }
                        items(otherReachableStops, key = { "reach_${it.stopId}" }) { stop ->
                            ChangeLastStopOptionRow(
                                stop = stop,
                                subtitle = localizedTowardsLabel(context, stop.towardsLabel),
                                isCurrentDest = stop.stopId == currentDestStopId,
                                enabled = !isUpdating,
                                onClick = {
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

@Composable
private fun ChangeLastStopOptionRow(
    stop: StopDto,
    subtitle: String,
    isCurrentDest: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = if (isCurrentDest) {
            Celadon.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            1.dp,
            if (isCurrentDest) DeepGreenAccent.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stop.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isCurrentDest) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = PinkOrchid,
                ) {
                    Text(
                        text = stringResource(R.string.badge_current_dest),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = DeepInk,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun JourneySignalNeededBar(
    stopsLeft: Int,
    etaDestSec: Int,
    distToDestM: Double,
) {
    val context = LocalContext.current
    val minsLeft = ceil(etaDestSec / 60.0).toInt().coerceAtLeast(if (stopsLeft == 0) 0 else 1)
    val systemLocationOn = LocationHelper.isSystemLocationEnabled(context)

    Surface(
        color = PinkOrchid.copy(alpha = 0.38f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = PinkOrchid,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GpsOff,
                            contentDescription = null,
                            tint = DeepInk,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = stringResource(R.string.status_signal_needed),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = DeepInk,
                        )
                    }
                }

                Text(
                    text = stringResource(
                        R.string.journey_status_summary,
                        stopsLeft,
                        minsLeft,
                        localizedFormatDistance(context, distToDestM),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (!systemLocationOn) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.status_location_off_cell_blocked),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.btn_open_settings),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FlashingDestinationBanner(
    destName: String,
    minutesLeft: Int,
    distLeftM: Double,
) {
    val context = LocalContext.current
    val transition = rememberInfiniteTransition(label = "destFlash")
    val bgColor by transition.animateColor(
        initialValue = Celadon,
        targetValue = PinkOrchid,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "destFlashBg",
    )

    Surface(
        color = bgColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.NotificationsActive,
                contentDescription = null,
                tint = DeepInk,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(
                    R.string.banner_next_stop_dest,
                    destName,
                    minutesLeft,
                    localizedFormatDistance(context, distLeftM),
                ),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = DeepInk,
            )
        }
    }
}

@Composable
private fun JourneyStopTrackRow(
    stop: JourneyStopDto,
    isPrevious: Boolean,
    isCurrent: Boolean,
    isDestination: Boolean,
    isLastRow: Boolean,
    segmentProgressFraction: Float,
    nextStopEtaSec: Int?,
    nextStopDistM: Double?,
    source: JourneyPositionSource,
    hasCustomAlert: Boolean = false,
    onToggleAlert: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val transition = rememberInfiniteTransition(label = "currentBeacon")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )

    val rowAlpha = if (isPrevious) 0.44f else 1f
    val lineColor = when {
        isPrevious -> Color(0xFF94A3B8)
        isCurrent -> DeepGreenAccent
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val dotColor = when {
        isCurrent -> DeepGreenAccent
        isDestination -> DeepOrchidAccent
        isPrevious -> Color(0xFF94A3B8)
        else -> DeepBlueAccent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onToggleAlert != null) {
                    Modifier.clickable(onClick = onToggleAlert)
                } else {
                    Modifier
                }
            )
            .alpha(rowAlpha)
            .height(if (isCurrent && !isLastRow) 92.dp else 64.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Left distance column
        Box(
            modifier = Modifier
                .width(58.dp)
                .padding(top = 6.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Text(
                text = localizedFormatDistance(context, stop.distanceFromOriginM),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Center vertical track line + dot / live position marker
        Box(
            modifier = Modifier
                .width(34.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (!isLastRow) {
                Box(
                    modifier = Modifier
                        .padding(top = 14.dp)
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(lineColor.copy(alpha = if (isPrevious) 0.45f else 0.75f))
                )
            }

            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Celadon.copy(alpha = pulseAlpha)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(DeepGreenAccent),
                    )
                }
                if (!isLastRow && segmentProgressFraction > 0.03f) {
                    Box(
                        modifier = Modifier
                            .padding(top = (22 + (segmentProgressFraction * 44)).dp)
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(DeepTealAccent),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(if (isDestination) 15.dp else 11.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
        }

        // Right stop details
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 3.dp, start = 4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stop.name,
                    style = if (isCurrent || isDestination) {
                        MaterialTheme.typography.bodyMedium
                    } else {
                        MaterialTheme.typography.bodySmall
                    },
                    fontWeight = if (isCurrent || isDestination) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (isPrevious) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (hasCustomAlert && !isPrevious) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = SkyBlueLight,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsActive,
                                contentDescription = null,
                                tint = DeepInk,
                                modifier = Modifier.size(10.dp),
                            )
                            Text(
                                text = stringResource(R.string.badge_alert),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = DeepInk,
                            )
                        }
                    }
                }
                if (isCurrent) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Celadon,
                    ) {
                        Text(
                            text = stringResource(R.string.badge_current),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = DeepInk,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                } else if (isDestination) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = PinkOrchid,
                    ) {
                        Text(
                            text = stringResource(R.string.map_pin_dest),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = DeepInk,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                } else if (isPrevious) {
                    Text(
                        text = stringResource(R.string.label_passed),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (isCurrent && !isLastRow && nextStopEtaSec != null && nextStopDistM != null) {
                val mins = ceil(nextStopEtaSec / 60.0).toInt().coerceAtLeast(1)
                Text(
                    text = stringResource(
                        R.string.next_stop_eta,
                        mins,
                        localizedFormatDistance(context, nextStopDistM),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = DeepGreenAccent,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun AddDestinationAlertDialog(
    destinationName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.NotificationsActive,
                contentDescription = null,
                tint = DeepGreenAccent,
            )
        },
        title = { Text(stringResource(R.string.dialog_add_alert_title)) },
        text = {
            Text(
                text = stringResource(R.string.dialog_add_alert_body, destinationName),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(stringResource(R.string.btn_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_cancel))
            }
        },
    )
}

@Composable
fun ArrivalConfirmBanner(
    destinationName: String,
    onConfirmArrival: () -> Unit,
    onKeepTracking: () -> Unit,
) {
    Surface(
        color = Celadon,
        border = BorderStroke(1.dp, DeepGreenAccent),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = DeepGreenAccent,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.arrival_prompt_title, destinationName),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = DeepInk,
                    )
                    Text(
                        text = stringResource(R.string.arrival_prompt_body),
                        style = MaterialTheme.typography.labelSmall,
                        color = DeepInk.copy(alpha = 0.85f),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onKeepTracking,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(R.string.btn_keep_tracking),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = DeepInk,
                    )
                }
                Button(
                    onClick = onConfirmArrival,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DeepGreenAccent,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(R.string.btn_confirm_arrival_end),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JourneyEndScreen(
    summary: JourneySummaryData,
    busEndContext: StopEndContextResponse? = null,
    isLoadingEndContext: Boolean = false,
    onBackToTracker: () -> Unit,
    onPlanReturnJourney: () -> Unit,
) {
    val context = LocalContext.current
    BackHandler(onBack = onBackToTracker)

    val durationText = remember(summary.durationSec, context) {
        val mins = summary.durationSec / 60L
        val secs = summary.durationSec % 60L
        if (mins > 0) context.getString(R.string.fmt_duration_min_sec, mins, secs)
        else context.getString(R.string.fmt_duration_sec, secs)
    }

    val isMetro = summary.transitMode == TransitMode.METRO
    val metroDetails = summary.metroStationDetails
    val gates = metroDetails?.gates.orEmpty()
    var selectedGate by remember(summary.destinationStopId, gates.size) {
        mutableStateOf<MetroGateDto?>(gates.firstOrNull())
    }

    val pickupLat = selectedGate?.lat?.takeIf { it != 0.0 }
        ?: summary.destinationLat.takeIf { it != 0.0 }
        ?: busEndContext?.lat
        ?: 0.0
    val pickupLon = selectedGate?.lon?.takeIf { it != 0.0 }
        ?: summary.destinationLon.takeIf { it != 0.0 }
        ?: busEndContext?.lon
        ?: 0.0
    val pickupLabel = selectedGate?.let { g ->
        "${summary.destinationName} (${g.gateName})"
    } ?: summary.destinationName

    val nearbyAreas = if (isMetro) {
        metroDetails?.nearbyAreas.orEmpty()
    } else {
        busEndContext?.nearbyAreas.orEmpty()
    }
    val nearbyFeeders = if (isMetro) {
        metroDetails?.nearbyFeeders.orEmpty()
    } else {
        busEndContext?.nearbyFeeders.orEmpty()
    }
    val nearbyBusStops = if (isMetro) {
        metroDetails?.nearbyBusStops.orEmpty()
    } else {
        busEndContext?.nearbyBusStops.orEmpty()
    }
    val nearbyMetroStations = if (!isMetro) busEndContext?.nearbyMetro.orEmpty() else emptyList()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val arrived = summary.arrivedAtDestination
            val heroGradient = if (arrived) {
                Brush.verticalGradient(
                    colors = listOf(
                        DeepGreenAccent.copy(alpha = 0.20f),
                        Celadon.copy(alpha = 0.32f),
                    ),
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    ),
                )
            }
            val heroBorderColor = if (arrived) {
                DeepGreenAccent.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
            val heroAccent = if (arrived) DeepGreenAccent else MaterialTheme.colorScheme.onSurfaceVariant

            Surface(
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, heroBorderColor),
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(heroGradient)
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = heroAccent.copy(alpha = 0.16f),
                        modifier = Modifier.size(64.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (arrived) Icons.Filled.CheckCircle else Icons.Filled.Flag,
                                contentDescription = null,
                                tint = heroAccent,
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }
                    Text(
                        text = stringResource(
                            if (arrived) R.string.journey_arrived_hero else R.string.journey_ended_hero
                        ),
                        fontSize = 36.sp,
                        lineHeight = 40.sp,
                        letterSpacing = 1.5.sp,
                        fontWeight = FontWeight.Black,
                        color = if (arrived) DeepGreenAccent else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = summary.destinationName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Celadon,
                        ) {
                            Text(
                                text = summary.routeNumber.ifBlank {
                                    if (isMetro) "Metro" else stringResource(R.string.map_pin_bus)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = DeepInk,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        Text(
                            text = summary.originName,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = summary.destinationName,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
            }

            // Trip Metrics Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SummaryMetricRow(stringResource(R.string.metric_duration), durationText)
                    SummaryMetricRow(
                        stringResource(R.string.metric_distance_tracked),
                        localizedFormatDistance(context, summary.distanceTraveledM),
                    )
                    SummaryMetricRow(
                        stringResource(R.string.metric_stops_covered),
                        "${summary.stopsCompleted} / ${summary.totalStops}",
                    )
                    if (isMetro && summary.fareTokenInr != null && summary.fareTokenInr > 0) {
                        val cardVal = summary.fareSmartCardInr?.let { " • Card ₹${it.toInt()}" }.orEmpty()
                        SummaryMetricRow(
                            stringResource(R.string.metro_fare_token),
                            "₹${summary.fareTokenInr.toInt()}$cardVal",
                        )
                    }
                }
            }

            if (isLoadingEndContext && !isMetro) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // Metro Exit Gates (tappable to pick pickup gate + launch Maps)
            if (isMetro && gates.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DoorFront,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.end_exit_gates),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        gates.forEach { gate ->
                            val isSelected = selectedGate == gate
                            Surface(
                                onClick = { selectedGate = gate },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                    ) {
                                        Text(
                                            text = gate.gateName,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                        )
                                    }
                                    Text(
                                        text = gate.landmark.ifBlank { "Station Exit" },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (gate.lat != 0.0 || gate.lon != 0.0) {
                                        TextButton(
                                            onClick = {
                                                RideHailingLauncher.openInMaps(
                                                    context,
                                                    gate.lat,
                                                    gate.lon,
                                                    "${summary.destinationName} ${gate.gateName}",
                                                )
                                            },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text(
                                                text = stringResource(R.string.end_open_maps),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Nearby Areas
            if (nearbyAreas.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Place,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.end_nearby_areas),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            nearbyAreas.take(10).forEach { area ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    Text(
                                        text = area,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Connecting Metro (for Bus) & Last-Mile Feeders / Bus Stops
            if (nearbyMetroStations.isNotEmpty() || nearbyFeeders.isNotEmpty() || nearbyBusStops.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (nearbyMetroStations.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DirectionsSubway,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.end_connecting_metro),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                            nearbyMetroStations.take(3).forEach { ms ->
                                val distPart = ms.distanceM?.let { " (${localizedFormatDistance(context, it)})" }.orEmpty()
                                Text(
                                    text = "• ${ms.name}$distPart",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        if (nearbyFeeders.isNotEmpty() || nearbyBusStops.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.end_nearby_feeders),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            nearbyFeeders.take(4).forEach { f ->
                                Text(
                                    text = "• ${f.mode}: ${f.longName.ifBlank { f.nearestStopName }} (~${f.headwayMinutes} min)",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (nearbyBusStops.isNotEmpty()) {
                                Text(
                                    text = nearbyBusStops.take(5).joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Book Last-Mile Ride: Rapido, Uber, Ola
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.end_book_ride_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    selectedGate?.let { g ->
                        Text(
                            text = stringResource(R.string.end_pickup_gate_fmt, g.gateName),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                RideHailingLauncher.launchRideHailing(
                                    context,
                                    RideHailingProvider.RAPIDO,
                                    pickupLat,
                                    pickupLon,
                                    pickupLabel,
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFFACC15),
                                contentColor = Color(0xFF0F172A),
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.TwoWheeler, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.btn_open_rapido),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        Button(
                            onClick = {
                                RideHailingLauncher.launchRideHailing(
                                    context,
                                    RideHailingProvider.UBER,
                                    pickupLat,
                                    pickupLon,
                                    pickupLabel,
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF0F172A),
                                contentColor = Color.White,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.LocalTaxi, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.btn_open_uber),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        Button(
                            onClick = {
                                RideHailingLauncher.launchRideHailing(
                                    context,
                                    RideHailingProvider.OLA,
                                    pickupLat,
                                    pickupLon,
                                    pickupLabel,
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF16A34A),
                                contentColor = Color.White,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.LocalTaxi, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.btn_open_ola),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
            }

            Button(
                onClick = onBackToTracker,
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
                    if (isMetro) Icons.Filled.DirectionsSubway else Icons.Filled.DirectionsBus,
                    contentDescription = null,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        if (isMetro) R.string.btn_back_to_home else R.string.btn_back_to_bus_tracker
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            OutlinedButton(
                onClick = onPlanReturnJourney,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(Icons.Filled.SwapHoriz, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.btn_plan_return_journey),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun SummaryMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

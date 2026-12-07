package com.delhibus.live.ui.journey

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AddAlert
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delhibus.live.R
import com.delhibus.live.localizedFormatDistance
import com.delhibus.live.model.JourneyPositionSource
import com.delhibus.live.model.JourneyRouteOptionDto
import com.delhibus.live.model.JourneyStopDto
import com.delhibus.live.model.JourneySummaryData
import com.delhibus.live.model.LiveTrackViewMode
import com.delhibus.live.notifications.ActiveJourneySession
import com.delhibus.live.notifications.JourneyNotifier
import com.delhibus.live.ui.corridor.TicketTripInfo
import com.delhibus.live.ui.corridor.TrackViewModePill
import com.delhibus.live.ui.corridor.WhatsAppTicketHelperDialog
import com.delhibus.live.ui.theme.Celadon
import com.delhibus.live.ui.theme.DeepBlueAccent
import com.delhibus.live.ui.theme.DeepGreenAccent
import com.delhibus.live.ui.theme.DeepInk
import com.delhibus.live.ui.theme.DeepOrchidAccent
import com.delhibus.live.ui.theme.DeepTealAccent
import com.delhibus.live.ui.theme.PinkOrchid
import com.delhibus.live.ui.theme.SkyBlueLight
import com.delhibus.live.ui.theme.SoftCyan
import kotlin.math.ceil

@Composable
fun JourneyTrackScreen(
    routeOptions: List<JourneyRouteOptionDto>,
    selectedRouteId: String?,
    isLoading: Boolean,
    error: String?,
    session: ActiveJourneySession?,
    destPreAlertEnabled: Boolean = true,
    defaultTrackViewMode: LiveTrackViewMode = LiveTrackViewMode.ROAD,
    onSelectRouteOption: (JourneyRouteOptionDto) -> Unit,
    onToggleDestPreAlert: (Boolean) -> Unit = {},
    onToggleCustomStopAlert: (Int) -> Unit = {},
    onBackToTracker: () -> Unit = {},
    onEndJourney: () -> Unit,
) {
    var showEndConfirmDialog by remember { mutableStateOf(false) }
    var showTicketDialog by remember { mutableStateOf(false) }
    var showAddAlertDialog by remember { mutableStateOf(false) }
    var journeyViewMode by remember(defaultTrackViewMode) { mutableStateOf(defaultTrackViewMode) }

    BackHandler {
        onBackToTracker()
    }

    val activeRoute = session?.route ?: routeOptions.firstOrNull { it.routeId == selectedRouteId }
        ?: routeOptions.firstOrNull()
    val estimate = session?.estimate
    val isLost = estimate?.isPositionLost == true
    val customAlertIndices = session?.customAlertStopIndices.orEmpty()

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
        AddJourneyAlertDialog(
            stops = activeRoute.stops,
            currentStopIndex = estimate?.currentStopIndex ?: 0,
            destPreAlertEnabled = destPreAlertEnabled,
            customAlertIndices = customAlertIndices,
            onToggleDestPreAlert = onToggleDestPreAlert,
            onToggleStopAlert = onToggleCustomStopAlert,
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
                            Text(
                                text = "${session?.originName ?: stringResource(R.string.label_start)} → ${session?.destinationName ?: stringResource(R.string.label_destination)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(Modifier.width(8.dp))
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

                if (activeRoute != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TrackViewModePill(
                            label = stringResource(R.string.tab_timeline),
                            icon = Icons.Filled.Route,
                            selected = journeyViewMode == LiveTrackViewMode.ROAD,
                            onClick = { journeyViewMode = LiveTrackViewMode.ROAD },
                            modifier = Modifier.weight(1f),
                        )
                        TrackViewModePill(
                            label = stringResource(R.string.tab_delhi_map),
                            icon = Icons.Filled.Map,
                            selected = journeyViewMode == LiveTrackViewMode.MAP,
                            onClick = { journeyViewMode = LiveTrackViewMode.MAP },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (estimate != null && activeRoute != null) {
                    JourneyLiveStatusStrip(
                        estimateSource = estimate.source,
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
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                onClick = { showTicketDialog = true },
                                shape = RoundedCornerShape(8.dp),
                                color = Celadon,
                                border = BorderStroke(1.dp, DeepGreenAccent.copy(alpha = 0.45f)),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ConfirmationNumber,
                                        contentDescription = null,
                                        tint = DeepInk,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = stringResource(R.string.btn_buy_ticket),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = DeepInk,
                                        maxLines = 1,
                                    )
                                }
                            }

                            Surface(
                                onClick = { showAddAlertDialog = true },
                                shape = RoundedCornerShape(8.dp),
                                color = if (customAlertIndices.isNotEmpty() || destPreAlertEnabled) {
                                    SkyBlueLight
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (customAlertIndices.isNotEmpty() || destPreAlertEnabled) {
                                        DeepBlueAccent.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AddAlert,
                                        contentDescription = null,
                                        tint = DeepInk,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    val alertLabel = if (customAlertIndices.isNotEmpty()) {
                                        stringResource(R.string.btn_add_alert_count, customAlertIndices.size)
                                    } else {
                                        stringResource(R.string.btn_add_alert)
                                    }
                                    Text(
                                        text = alertLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = DeepInk,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

                    DestinationPreAlertToggleStrip(
                        enabled = destPreAlertEnabled,
                        onToggle = onToggleDestPreAlert,
                    )
                }

                if (session?.isOneStopDestinationBannerActive == true && estimate != null) {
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
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(if (isLost) 0.32f else 1f),
                            )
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
                                bottom = if (isLost) 44.dp else 14.dp,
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

                    if (isLost) {
                        Text(
                            text = stringResource(R.string.label_no_gps),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 10.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun JourneyLiveStatusStrip(
    estimateSource: JourneyPositionSource,
    stopsLeft: Int,
    etaDestSec: Int,
    distToDestM: Double,
) {
    val context = LocalContext.current
    val (sourceIcon, sourceLabel, sourceBg) = when (estimateSource) {
        JourneyPositionSource.GPS -> Triple(Icons.Filled.GpsFixed, stringResource(R.string.status_live_gps), Celadon)
        JourneyPositionSource.CELL_TOWER -> Triple(Icons.Filled.LocationSearching, stringResource(R.string.status_cell_tower), SkyBlueLight)
        JourneyPositionSource.DEAD_RECKONING -> Triple(Icons.Filled.LocationSearching, stringResource(R.string.status_estimating), SkyBlueLight)
        JourneyPositionSource.UNAVAILABLE -> Triple(Icons.Filled.GpsOff, stringResource(R.string.status_signal_needed), PinkOrchid)
    }
    val minsLeft = ceil(etaDestSec / 60.0).toInt().coerceAtLeast(if (stopsLeft == 0) 0 else 1)

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = sourceBg,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = sourceIcon,
                        contentDescription = null,
                        tint = DeepInk,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = sourceLabel,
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
    }
}

@Composable
private fun DestinationPreAlertToggleStrip(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Surface(
        onClick = { onToggle(!enabled) },
        color = if (enabled) Celadon.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceContainerLow,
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (enabled) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsOff,
                    contentDescription = null,
                    tint = if (enabled) DeepGreenAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Column {
                    Text(
                        text = stringResource(R.string.alert_before_dest_title),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(
                            if (enabled) R.string.alert_before_dest_on else R.string.alert_before_dest_off
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
            )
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
private fun AddJourneyAlertDialog(
    stops: List<JourneyStopDto>,
    currentStopIndex: Int,
    destPreAlertEnabled: Boolean,
    customAlertIndices: Set<Int>,
    onToggleDestPreAlert: (Boolean) -> Unit,
    onToggleStopAlert: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val upcomingStops = remember(stops, currentStopIndex) {
        stops.mapIndexedNotNull { idx, stop ->
            if (idx > currentStopIndex) idx to stop else null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_journey_alerts_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = { onToggleDestPreAlert(!destPreAlertEnabled) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (destPreAlertEnabled) Celadon.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.alert_before_dest_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.dialog_journey_alerts_dest_sub),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = destPreAlertEnabled,
                            onCheckedChange = onToggleDestPreAlert,
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.dialog_journey_alerts_pick_stops),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (upcomingStops.isEmpty()) {
                    Text(
                        text = stringResource(R.string.dialog_journey_alerts_no_stops),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(upcomingStops, key = { (idx, s) -> "${idx}_${s.stopId}" }) { (idx, stop) ->
                            val checked = idx in customAlertIndices
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onToggleStopAlert(idx) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onToggleStopAlert(idx) },
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stop.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = localizedFormatDistance(context, stop.distanceFromOriginM),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.btn_done))
            }
        },
    )
}

@Composable
fun JourneyEndScreen(
    summary: JourneySummaryData,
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

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = if (summary.arrivedAtDestination) Icons.Filled.CheckCircle else Icons.Filled.Flag,
                contentDescription = null,
                tint = DeepGreenAccent,
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(
                    if (summary.arrivedAtDestination) R.string.journey_dest_reached else R.string.journey_ended
                ),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Celadon,
                ) {
                    Text(
                        text = summary.routeNumber.ifBlank { stringResource(R.string.map_pin_bus) },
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = summary.destinationName,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }

            Spacer(Modifier.height(20.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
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
                }
            }

            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onBackToTracker,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DeepGreenAccent,
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Icon(Icons.Filled.DirectionsBus, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.btn_back_to_bus_tracker),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(10.dp))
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

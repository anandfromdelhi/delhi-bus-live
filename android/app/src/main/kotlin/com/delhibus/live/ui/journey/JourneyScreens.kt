package com.delhibus.live.ui.journey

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
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delhibus.live.model.JourneyPositionSource
import com.delhibus.live.model.JourneyRouteOptionDto
import com.delhibus.live.model.JourneyStopDto
import com.delhibus.live.model.JourneySummaryData
import com.delhibus.live.notifications.ActiveJourneySession
import com.delhibus.live.notifications.JourneyNotifier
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
    onSelectRouteOption: (JourneyRouteOptionDto) -> Unit,
    onEndJourney: () -> Unit,
) {
    val context = LocalContext.current
    var showEndConfirmDialog by remember { mutableStateOf(false) }

    BackHandler {
        showEndConfirmDialog = true
    }

    if (showEndConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showEndConfirmDialog = false },
            title = { Text("End Journey?") },
            text = { Text("Stop live GPS & cell-tower tracking and view your journey summary?") },
            confirmButton = {
                Button(
                    onClick = {
                        showEndConfirmDialog = false
                        onEndJourney()
                    }
                ) {
                    Text("End Journey")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndConfirmDialog = false }) {
                    Text("Continue")
                }
            },
        )
    }

    val activeRoute = session?.route ?: routeOptions.firstOrNull { it.routeId == selectedRouteId }
        ?: routeOptions.firstOrNull()
    val estimate = session?.estimate
    val isLost = estimate?.isPositionLost == true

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
                                text = activeRoute?.routeNumber?.ifBlank { "BUS" } ?: "BUS",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = DeepInk,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Live Journey",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${session?.originName ?: "Start"} → ${session?.destinationName ?: "Destination"}",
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
                            text = "End Journey",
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
                                        text = "Bus ${option.routeNumber}",
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    )
                                },
                            )
                        }
                    }
                }

                if (estimate != null && activeRoute != null) {
                    JourneyLiveStatusStrip(
                        estimateSource = estimate.source,
                        stopsLeft = estimate.stopsLeftToDestination,
                        etaDestSec = estimate.etaToDestSec,
                        distToDestM = estimate.distToDestM,
                        towersMapped = session.towersMappedThisTrip,
                        storedTowers = session.cellStoreStats.towerCount,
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
                            text = "Loading journey route stops...",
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
                        Button(onClick = onEndJourney) {
                            Text("Back to Tracker")
                        }
                    }
                }
                activeRoute != null -> {
                    val stops = activeRoute.stops
                    val currentIdx = estimate?.currentStopIndex ?: 0
                    val nextIdx = estimate?.nextStopIndex ?: 1.coerceAtMost(stops.lastIndex)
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
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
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
                            )
                        }
                    }

                    if (isLost) {
                        GpsUnavailableOverlay(
                            onEnableGpsClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(20.dp),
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
    towersMapped: Int,
    storedTowers: Int,
) {
    val (sourceIcon, sourceLabel, sourceBg) = when (estimateSource) {
        JourneyPositionSource.GPS -> Triple(Icons.Filled.GpsFixed, "Live GPS", Celadon)
        JourneyPositionSource.CELL_TOWER -> Triple(Icons.Filled.CellTower, "Cell Towers", SoftCyan)
        JourneyPositionSource.DEAD_RECKONING -> Triple(Icons.Filled.LocationSearching, "Estimating", SkyBlueLight)
        JourneyPositionSource.UNAVAILABLE -> Triple(Icons.Filled.GpsOff, "GPS Unavailable", PinkOrchid)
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

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "$stopsLeft stops left • ~$minsLeft min • ${JourneyNotifier.formatDistance(distToDestM)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (storedTowers > 0 || towersMapped > 0) {
                    Text(
                        text = "Cell map: $storedTowers towers (+$towersMapped this ride)",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                text = "Next stop is destination: $destName (~$minutesLeft min • ${JourneyNotifier.formatDistance(distLeftM)} left)",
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
) {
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
                text = JourneyNotifier.formatDistance(stop.distanceFromOriginM),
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
                if (isCurrent) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Celadon,
                    ) {
                        Text(
                            text = if (source == JourneyPositionSource.CELL_TOWER) "YOU (CELL)" else "CURRENT",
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
                            text = "DEST",
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = DeepInk,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                } else if (isPrevious) {
                    Text(
                        text = "Passed",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (isCurrent && !isLastRow && nextStopEtaSec != null && nextStopDistM != null) {
                val mins = ceil(nextStopEtaSec / 60.0).toInt().coerceAtLeast(1)
                Text(
                    text = "Next stop in ~$mins min (${JourneyNotifier.formatDistance(nextStopDistM)})",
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
private fun GpsUnavailableOverlay(
    onEnableGpsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.GpsOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = "GPS Signal Unavailable",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Waiting for GPS lock or known cell towers along this route. " +
                    "Ensure Location is turned ON and Battery Saver is OFF.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onEnableGpsClick) {
                Text("Check Location Settings")
            }
        }
    }
}

@Composable
fun JourneyEndScreen(
    summary: JourneySummaryData,
    onBackToTracker: () -> Unit,
    onPlanReturnJourney: () -> Unit,
) {
    BackHandler(onBack = onBackToTracker)

    val durationText = remember(summary.durationSec) {
        val mins = summary.durationSec / 60L
        val secs = summary.durationSec % 60L
        if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
    }
    val storeSizeText = remember(summary.cellStoreSizeBytes) {
        if (summary.cellStoreSizeBytes < 1024L) {
            "${summary.cellStoreSizeBytes} B"
        } else {
            "${(summary.cellStoreSizeBytes / 1024.0).toInt().coerceAtLeast(1)} KB"
        }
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
                text = if (summary.arrivedAtDestination) "Destination Reached!" else "Journey Ended",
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
                        text = summary.routeNumber.ifBlank { "Bus" },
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
                    SummaryMetricRow("Duration", durationText)
                    SummaryMetricRow("Distance tracked", JourneyNotifier.formatDistance(summary.distanceTraveledM))
                    SummaryMetricRow("Stops covered", "${summary.stopsCompleted} / ${summary.totalStops}")
                    SummaryMetricRow(
                        "Cell towers mapped",
                        "+${summary.towersMappedThisTrip} this ride (${summary.totalStoredTowers} saved • $storeSizeText)",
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
                    text = "Back to Bus Tracker",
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
                    text = "Plan Return Journey",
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

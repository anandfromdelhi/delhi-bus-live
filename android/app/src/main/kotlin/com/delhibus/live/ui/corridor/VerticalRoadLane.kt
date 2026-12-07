package com.delhibus.live.ui.corridor

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delhibus.live.R
import com.delhibus.live.localizedRoadLabel
import com.delhibus.live.model.ApproachingBusDto
import com.delhibus.live.model.CorridorStopDto
import com.delhibus.live.model.RoadCorridorDto
import com.delhibus.live.model.SampleCorridorData
import com.delhibus.live.ui.theme.BabyBlueIce
import com.delhibus.live.ui.theme.Celadon
import com.delhibus.live.ui.theme.DeepGreenAccent
import com.delhibus.live.ui.theme.DeepInk
import com.delhibus.live.ui.theme.DeepOrchidAccent
import com.delhibus.live.ui.theme.DeepTealAccent
import com.delhibus.live.ui.theme.DelhiBusLiveTheme
import com.delhibus.live.ui.theme.ElectricAqua
import com.delhibus.live.ui.theme.LocalIsDarkTheme
import com.delhibus.live.ui.theme.Periwinkle
import com.delhibus.live.ui.theme.PinkOrchid
import com.delhibus.live.ui.theme.SkyBlueLight
import com.delhibus.live.ui.theme.SoftCyan
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

internal fun formatStopNameTwoLines(name: String): String {
    val trimmed = name.trim()
    val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.size <= 2) return trimmed
    var bestSplit = 1
    var bestDiff = Int.MAX_VALUE
    for (idx in 1 until words.size) {
        val leftLen = words.subList(0, idx).sumOf { it.length } + (idx - 1)
        val rightLen = words.subList(idx, words.size).sumOf { it.length } + (words.size - idx - 1)
        val diff = abs(leftLen - rightLen)
        if (diff < bestDiff) {
            bestDiff = diff
            bestSplit = idx
        }
    }
    return words.subList(0, bestSplit).joinToString(" ") +
        "\n" +
        words.subList(bestSplit, words.size).joinToString(" ")
}

internal data class EffectiveBusView(
    val distanceKm: Double,
    val etaMinutes: Int,
    val nearStop: String,
    val isEstimated: Boolean,
)

internal fun resolveEffectiveBusView(
    bus: ApproachingBusDto,
    useExpectedLocation: Boolean,
    extraElapsedSec: Int = 0,
): EffectiveBusView {
    if (!useExpectedLocation) {
        return EffectiveBusView(
            distanceKm = bus.distanceKm,
            etaMinutes = bus.etaMinutes,
            nearStop = bus.nearStop,
            isEstimated = false,
        )
    }
    val speed = bus.avgSpeedMps.coerceIn(2.0, 16.0)
    val baseExpectedKm = bus.expectedDistanceKm
        ?: (bus.distanceKm - (bus.lastPingSec.coerceAtLeast(0) * speed) / 1000.0).coerceAtLeast(0.0)
    val liveDriftKm = (extraElapsedSec.coerceAtLeast(0) * speed) / 1000.0
    val effectiveDistKm = (baseExpectedKm - liveDriftKm).coerceAtLeast(0.0)
    val remM = effectiveDistKm * 1000.0
    val effectiveEta = if (extraElapsedSec == 0 && bus.expectedEtaMinutes != null) {
        bus.expectedEtaMinutes
    } else if (remM <= 40.0) {
        0
    } else {
        max(1, ((remM / speed) / 60.0).roundToInt())
    }
    return EffectiveBusView(
        distanceKm = (effectiveDistKm * 100.0).roundToInt() / 100.0,
        etaMinutes = effectiveEta,
        nearStop = bus.expectedNearStop.ifBlank { bus.nearStop },
        isEstimated = true,
    )
}

private data class PlacedBusGroup(
    val id: String,
    val yDp: Dp,
    val buses: List<Pair<ApproachingBusDto, EffectiveBusView>>,
)

@Composable
fun VerticalRoadLane(
    corridor: RoadCorridorDto,
    originName: String,
    watchedVehicleId: String?,
    useExpectedBusLocation: Boolean = true,
    lastPollWallMs: Long = 0L,
    servedDestinations: List<String> = emptyList(),
    onBusClick: (ApproachingBusDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val roadAsphalt = if (isDark) Color(0xFF101020) else Color(0xFF263044)
    val roadStripe = if (isDark) Periwinkle.copy(alpha = 0.65f) else Color(0xFFE6EEFF)
    val originTextColor = if (isDark) Celadon else DeepGreenAccent
    val headerBg = if (isDark) Periwinkle.copy(alpha = 0.16f) else Periwinkle.copy(alpha = 0.35f)
    val nextBannerBg = if (isDark) Celadon.copy(alpha = 0.14f) else Celadon.copy(alpha = 0.42f)
    val trackSurfaceBg = MaterialTheme.colorScheme.surfaceContainerLowest

    // Single shared infinite animation for all live beacons on this road
    val infiniteTransition = rememberInfiniteTransition(label = "laneBeacon")
    val beaconPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "beaconPhase",
    )

    val horizontalScrollState = rememberScrollState()
    val verticalScrollState = rememberScrollState()

    var extraElapsedSec by remember(lastPollWallMs, useExpectedBusLocation) { mutableIntStateOf(0) }
    LaunchedEffect(lastPollWallMs, useExpectedBusLocation) {
        extraElapsedSec = 0
        if (useExpectedBusLocation && lastPollWallMs > 0L) {
            while (true) {
                delay(4_000L)
                extraElapsedSec = ((System.currentTimeMillis() - lastPollWallMs) / 1000L)
                    .toInt()
                    .coerceIn(0, 60)
            }
        }
    }

    val effectiveBuses = remember(corridor.approachingBuses, useExpectedBusLocation, extraElapsedSec) {
        corridor.approachingBuses.map { bus ->
            bus to resolveEffectiveBusView(bus, useExpectedBusLocation, extraElapsedSec)
        }
    }

    val nextBusPair = remember(effectiveBuses) {
        effectiveBuses.minByOrNull { it.second.distanceKm }
    }
    val soonestEtaMin = remember(effectiveBuses, corridor.soonestEtaMin) {
        effectiveBuses.minOfOrNull { it.second.etaMinutes } ?: corridor.soonestEtaMin
    }

    Card(
        modifier = modifier.fillMaxSize(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Road name header
            Surface(
                color = headerBg,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = localizedRoadLabel(context, corridor.roadLabel),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (soonestEtaMin != null) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Celadon,
                            border = BorderStroke(1.dp, DeepGreenAccent.copy(alpha = 0.35f)),
                        ) {
                            Text(
                                text = if (soonestEtaMin == 0) {
                                    stringResource(R.string.eta_due)
                                } else {
                                    stringResource(R.string.eta_min_full, soonestEtaMin)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = DeepInk,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            // Destination coverage strip when tracking multiple destinations
            if (servedDestinations.isNotEmpty()) {
                Surface(
                    color = if (isDark) DeepTealAccent.copy(alpha = 0.25f) else SkyBlueLight.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.road_to_prefix, servedDestinations.joinToString(" • ")),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) SkyBlueLight else DeepTealAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }

            // Interchange transfer strip when this corridor leads to a transfer hub
            if (corridor.corridorKind == "interchange" && corridor.interchangeStop != null) {
                val onwardRoutes = corridor.onwardRouteNumbers.take(4).joinToString(", ")
                val onwardInfo = if (onwardRoutes.isNotBlank()) {
                    stringResource(R.string.road_change_for, onwardRoutes, corridor.onwardLiveBusesCount)
                } else {
                    stringResource(R.string.road_transfer_stop)
                }
                Surface(
                    color = if (isDark) DeepTealAccent.copy(alpha = 0.25f) else SkyBlueLight.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.road_via_interchange, corridor.interchangeStop.name, onwardInfo),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) SkyBlueLight else DeepTealAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }

            // Slim sticky "Next Bus" banner
            if (nextBusPair != null) {
                val (nextBus, nextView) = nextBusPair
                Surface(
                    color = nextBannerBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val nextPrefix = stringResource(R.string.road_next_prefix)
                        val arrivingNow = stringResource(R.string.road_arriving_now)
                        val inMin = stringResource(R.string.road_in_min, nextView.etaMinutes)
                        val nearStop = if (nextView.nearStop.isNotBlank()) {
                            stringResource(R.string.road_near_stop, nextView.nearStop)
                        } else {
                            ""
                        }
                        Text(
                            text = buildString {
                                append(nextPrefix)
                                append(nextBus.routeNumber)
                                if (nextBus.isElectric) append(" (EV)")
                                append(if (nextView.etaMinutes == 0) arrivingNow else inMin)
                                append(nearStop)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Full-card track: uniform stop spacing, horizontal scroll moves entire card (names + line + buses)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(trackSurfaceBg)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                val viewportWidthDp = maxWidth
                val density = LocalDensity.current

                val orderedStops = remember(corridor.corridorStops) {
                    corridor.corridorStops.sortedByDescending { it.distanceKm }
                }
                val stopStepDp = 50.dp
                val topPadDp = 24.dp
                val bottomPadDp = 34.dp
                val stopCount = orderedStops.size
                val bottomYDp = if (stopCount == 0) {
                    topPadDp + 72.dp
                } else {
                    topPadDp + (stopStepDp * stopCount)
                }
                val trackHeightDp = bottomYDp + bottomPadDp

                val stopPositions = remember(orderedStops, topPadDp, stopStepDp) {
                    orderedStops.mapIndexed { idx, stop ->
                        stop to (topPadDp + stopStepDp * idx)
                    }
                }

                val busMinY = topPadDp
                val placedGroups = remember(
                    effectiveBuses,
                    stopPositions,
                    bottomYDp,
                    busMinY,
                ) {
                    groupAndPlaceBusesNonOverlapping(
                        buses = effectiveBuses,
                        rawY = { distKm ->
                            interpolateBusY(
                                busDistKm = distKm,
                                stopPositions = stopPositions,
                                topPadDp = topPadDp,
                                bottomYDp = bottomYDp,
                            )
                        },
                        minVerticalGap = 38.dp,
                        minY = busMinY,
                        maxY = bottomYDp - 14.dp,
                    )
                }

                val roadClearanceDp = 18.dp
                val leftWidth = maxOf(viewportWidthDp * 0.5f - roadClearanceDp, 210.dp)
                val roadCenterDp = leftWidth + roadClearanceDp
                val rightStartX = roadCenterDp + roadClearanceDp
                val rightStartXPx = with(density) { rightStartX.roundToPx() }
                val maxBusesInRow = placedGroups.maxOfOrNull { it.buses.size } ?: 1
                val neededBusAreaWidth = maxOf(
                    viewportWidthDp * 0.5f - roadClearanceDp,
                    (maxBusesInRow * 106).dp + 14.dp,
                )
                val virtualWidthDp = rightStartX + neededBusAreaWidth

                LaunchedEffect(trackHeightDp) {
                    verticalScrollState.scrollTo(verticalScrollState.maxValue)
                }

                LaunchedEffect(corridor.corridorId, viewportWidthDp, roadCenterDp) {
                    val centerScrollPx = with(density) { (roadCenterDp - viewportWidthDp * 0.5f).roundToPx() }
                    horizontalScrollState.scrollTo(centerScrollPx.coerceIn(0, horizontalScrollState.maxValue))
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(horizontalScrollState)
                        .verticalScroll(verticalScrollState)
                ) {
                    Box(
                        modifier = Modifier
                            .width(virtualWidthDp)
                            .height(trackHeightDp)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val roadCenterX = with(density) { roadCenterDp.toPx() }
                            val roadWidthPx = with(density) { 26.dp.toPx() }
                            val topY = with(density) { topPadDp.toPx() }
                            val bottomY = with(density) { bottomYDp.toPx() }

                            drawRoundRect(
                                color = roadAsphalt,
                                topLeft = Offset(roadCenterX - roadWidthPx / 2f, topY - 10f),
                                size = Size(roadWidthPx, (bottomY - topY) + 20f),
                                cornerRadius = CornerRadius(roadWidthPx / 2f, roadWidthPx / 2f),
                            )

                            drawLine(
                                color = roadStripe,
                                start = Offset(roadCenterX, topY),
                                end = Offset(roadCenterX, bottomY),
                                strokeWidth = with(density) { 2.dp.toPx() },
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 14f), 0f),
                            )

                            stopPositions.forEach { (_, yDp) ->
                                val yPx = with(density) { yDp.toPx() }
                                drawCircle(
                                    color = Color.White,
                                    radius = with(density) { 5.dp.toPx() },
                                    center = Offset(roadCenterX - roadWidthPx / 2f + 2f, yPx),
                                )
                                drawCircle(
                                    color = SkyBlueLight,
                                    radius = with(density) { 3.2.dp.toPx() },
                                    center = Offset(roadCenterX - roadWidthPx / 2f + 2f, yPx),
                                )
                            }

                            drawCircle(
                                color = Color.White,
                                radius = with(density) { 8.5.dp.toPx() },
                                center = Offset(roadCenterX, bottomY),
                            )
                            drawCircle(
                                color = Celadon,
                                radius = with(density) { 5.8.dp.toPx() },
                                center = Offset(roadCenterX, bottomY),
                            )
                        }

                        stopPositions.forEach { (stop, yDp) ->
                            key(stop.stopId) {
                                val yPx = with(density) { (yDp - 10.dp).coerceAtLeast(0.dp).roundToPx() }
                                val displayStopName = remember(stop.name) { formatStopNameTwoLines(stop.name) }
                                Row(
                                    modifier = Modifier
                                        .width(leftWidth)
                                        .offset { IntOffset(0, yPx) },
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = displayStopName,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 11.sp,
                                        lineHeight = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.End,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        val originYPx = with(density) { (bottomYDp - 14.dp).coerceAtLeast(0.dp).roundToPx() }
                        val formattedOriginName = remember(originName) { formatStopNameTwoLines(originName) }
                        Column(
                            modifier = Modifier
                                .width(leftWidth)
                                .offset { IntOffset(0, originYPx) },
                            horizontalAlignment = Alignment.End,
                        ) {
                            Text(
                                text = formattedOriginName,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = originTextColor,
                                textAlign = TextAlign.End,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.road_current_location),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                color = originTextColor.copy(alpha = 0.85f),
                                textAlign = TextAlign.End,
                            )
                        }

                        if (corridor.approachingBuses.isEmpty()) {
                            Surface(
                                modifier = Modifier
                                    .offset { IntOffset(rightStartXPx, with(density) { (bottomYDp / 2 - 18.dp).roundToPx() }) }
                                    .widthIn(max = (viewportWidthDp - rightStartX).coerceAtLeast(88.dp)),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = stringResource(R.string.road_no_approaching),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                )
                            }
                        } else {
                            placedGroups.forEach { group ->
                                key(group.id) {
                                    val targetYPx = with(density) { (group.yDp - 16.dp).coerceAtLeast(0.dp).toPx() }
                                    val animatedYPx by animateFloatAsState(
                                        targetValue = targetYPx,
                                        animationSpec = tween(durationMillis = 450),
                                        label = "busGroupY",
                                    )

                                    Row(
                                        modifier = Modifier
                                            .offset { IntOffset(rightStartXPx, animatedYPx.roundToInt()) },
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        group.buses.forEach { (bus, effView) ->
                                            key(bus.vehicleId) {
                                                CompactBusIconPill(
                                                    bus = bus,
                                                    effectiveEtaMinutes = effView.etaMinutes,
                                                    beaconPhase = beaconPhase,
                                                    isWatched = bus.vehicleId == watchedVehicleId,
                                                    onClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onBusClick(bus)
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

                // Soft top edge fade when stops continue above
                if (verticalScrollState.canScrollBackward) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(22.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(trackSurfaceBg, trackSurfaceBg.copy(alpha = 0f))
                                )
                            )
                    )
                }

                // Soft left edge fade when long stop names extend off-screen left
                if (horizontalScrollState.canScrollBackward) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(20.dp)
                            .fillMaxHeight()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(trackSurfaceBg, trackSurfaceBg.copy(alpha = 0f))
                                )
                            )
                    )
                }

                // Soft right edge fade when extra horizontal buses sit off-screen
                if (horizontalScrollState.canScrollForward) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(20.dp)
                            .fillMaxHeight()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(trackSurfaceBg.copy(alpha = 0f), trackSurfaceBg)
                                )
                            )
                    )
                }
            }
        }
    }
}

@Composable
fun CorridorSkeletonCard(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "shimmerAlpha",
    )
    val shimmerColor = Periwinkle.copy(alpha = alpha)

    Card(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .background(shimmerColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                repeat(7) { idx ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(0.62f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(BabyBlueIce.copy(alpha = alpha))
                        )
                        Spacer(Modifier.width(12.dp))
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(SkyBlueLight.copy(alpha = alpha))
                        )
                        Spacer(Modifier.width(12.dp))
                        if (idx % 2 == 0) {
                            Box(
                                modifier = Modifier
                                    .width(72.dp)
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PinkOrchid.copy(alpha = alpha))
                            )
                        } else {
                            Spacer(Modifier.width(72.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun interpolateBusY(
    busDistKm: Double,
    stopPositions: List<Pair<CorridorStopDto, Dp>>,
    topPadDp: Dp,
    bottomYDp: Dp,
): Dp {
    if (stopPositions.isEmpty()) return bottomYDp

    val firstStop = stopPositions.first().first
    val firstY = stopPositions.first().second
    if (busDistKm >= firstStop.distanceKm) {
        return (firstY - 12.dp).coerceAtLeast(topPadDp)
    }

    for (i in 0 until stopPositions.size - 1) {
        val (s0, y0) = stopPositions[i]
        val (s1, y1) = stopPositions[i + 1]
        if (busDistKm <= s0.distanceKm && busDistKm >= s1.distanceKm) {
            val span = s0.distanceKm - s1.distanceKm
            if (span <= 1e-4) return y0
            val t = ((s0.distanceKm - busDistKm) / span).toFloat().coerceIn(0f, 1f)
            return y0 + (y1 - y0) * t
        }
    }

    val (lastStop, lastY) = stopPositions.last()
    val span = lastStop.distanceKm
    if (span <= 1e-4) return bottomYDp
    val t = ((lastStop.distanceKm - busDistKm) / span).toFloat().coerceIn(0f, 1f)
    return lastY + (bottomYDp - lastY) * t
}

@Composable
private fun CompactBusIconPill(
    bus: ApproachingBusDto,
    effectiveEtaMinutes: Int,
    beaconPhase: Float,
    isWatched: Boolean,
    onClick: () -> Unit,
) {
    val isStale = bus.lastPingSec > 90
    val (bgColor, rippleColor) = when (bus.busType) {
        "blue_electric" -> ElectricAqua to DeepTealAccent
        "green_devi" -> Celadon to DeepGreenAccent
        "orange_cluster" -> PinkOrchid to DeepOrchidAccent
        else -> SoftCyan to DeepGreenAccent
    }

    val etaTag = if (effectiveEtaMinutes == 0) {
        stringResource(R.string.eta_due)
    } else {
        stringResource(R.string.eta_min_short, effectiveEtaMinutes)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        modifier = Modifier.alpha(if (isStale) 0.68f else 1f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!isStale) {
                LiveRippleBeacon(color = rippleColor, phase1 = beaconPhase)
            } else {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(rippleColor.copy(alpha = 0.55f))
                )
            }
            Text(
                text = bus.routeNumber,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = DeepInk,
            )
            Text(
                text = "· $etaTag",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = DeepInk.copy(alpha = 0.78f),
            )
            if (isWatched) {
                Icon(
                    imageVector = Icons.Filled.NotificationsActive,
                    contentDescription = stringResource(R.string.cd_alarm_active),
                    tint = DeepOrchidAccent,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

@Composable
private fun LiveRippleBeacon(
    color: Color,
    phase1: Float,
    modifier: Modifier = Modifier,
) {
    val phase2 = (phase1 + 0.5f) % 1f
    Canvas(modifier = modifier.size(14.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxRadius = size.minDimension / 2f
        val coreRadius = maxRadius * 0.34f

        drawCircle(
            color = color.copy(alpha = (1f - phase1) * 0.5f),
            radius = coreRadius + (maxRadius - coreRadius) * phase1,
            center = center,
        )
        drawCircle(
            color = color.copy(alpha = (1f - phase2) * 0.5f),
            radius = coreRadius + (maxRadius - coreRadius) * phase2,
            center = center,
        )
        drawCircle(
            color = color,
            radius = coreRadius,
            center = center,
        )
    }
}

private fun groupAndPlaceBusesNonOverlapping(
    buses: List<Pair<ApproachingBusDto, EffectiveBusView>>,
    rawY: (Double) -> Dp,
    minVerticalGap: Dp,
    minY: Dp,
    maxY: Dp,
): List<PlacedBusGroup> {
    if (buses.isEmpty()) return emptyList()
    val sorted = buses.sortedByDescending { it.second.distanceKm }

    val initialGroups = mutableListOf<MutableList<Pair<ApproachingBusDto, EffectiveBusView>>>()
    var currentAnchorY = rawY(sorted.first().second.distanceKm).coerceIn(minY, maxY)
    initialGroups.add(mutableListOf(sorted.first()))

    for (item in sorted.drop(1)) {
        val y = rawY(item.second.distanceKm).coerceIn(minY, maxY)
        if ((y - currentAnchorY) < minVerticalGap) {
            initialGroups.last().add(item)
        } else {
            initialGroups.add(mutableListOf(item))
            currentAnchorY = y
        }
    }

    val finalGroups = mutableListOf<PlacedBusGroup>()
    for (grp in initialGroups) {
        val avgY = (grp.sumOf { rawY(it.second.distanceKm).value.toDouble() } / grp.size).toFloat().dp.coerceIn(minY, maxY)
        val prev = finalGroups.lastOrNull()
        if (prev != null && (avgY - prev.yDp) < minVerticalGap) {
            val merged = prev.buses + grp
            finalGroups[finalGroups.lastIndex] = PlacedBusGroup(
                id = merged.joinToString("_") { it.first.vehicleId },
                yDp = prev.yDp,
                buses = merged,
            )
        } else {
            finalGroups.add(
                PlacedBusGroup(
                    id = grp.joinToString("_") { it.first.vehicleId },
                    yDp = avgY,
                    buses = grp,
                )
            )
        }
    }

    return finalGroups
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun VerticalRoadLanePreview() {
    DelhiBusLiveTheme {
        VerticalRoadLane(
            corridor = SampleCorridorData.previewResponse.corridors.first(),
            originName = "Safdurjung Hospital / AIIMS",
            watchedVehicleId = "DL51EV2044",
            onBusClick = {},
            modifier = Modifier.padding(8.dp),
        )
    }
}

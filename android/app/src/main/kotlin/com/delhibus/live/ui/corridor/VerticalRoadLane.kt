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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.delhibus.live.ui.theme.Periwinkle
import com.delhibus.live.ui.theme.PinkOrchid
import com.delhibus.live.ui.theme.SkyBlueLight
import com.delhibus.live.ui.theme.SoftCyan
import kotlin.math.max
import kotlin.math.roundToInt

private data class PlacedBusGroup(
    val id: String,
    val yDp: Dp,
    val buses: List<ApproachingBusDto>,
)

@Composable
fun VerticalRoadLane(
    corridor: RoadCorridorDto,
    originName: String,
    hasAlternateOrigin: Boolean,
    watchedVehicleId: String?,
    onSwitchRoad: () -> Unit,
    onBusClick: (ApproachingBusDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val haptic = LocalHapticFeedback.current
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

    val nextBus = remember(corridor.approachingBuses) {
        corridor.approachingBuses.minByOrNull { it.distanceKm }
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
                        text = corridor.roadLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (corridor.soonestEtaMin != null) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Celadon,
                            border = BorderStroke(1.dp, DeepGreenAccent.copy(alpha = 0.35f)),
                        ) {
                            Text(
                                text = if (corridor.soonestEtaMin == 0) "DUE" else "${corridor.soonestEtaMin} min",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = DeepInk,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            // Slim sticky "Next Bus" banner
            if (nextBus != null) {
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
                        Text(
                            text = buildString {
                                append("Next: ")
                                append(nextBus.routeNumber)
                                if (nextBus.isElectric) append(" (EV)")
                                append(if (nextBus.etaMinutes == 0) " arriving now" else " in ${nextBus.etaMinutes} min")
                                if (nextBus.nearStop.isNotBlank()) append(" • near ${nextBus.nearStop}")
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

                val busMinY = if (hasAlternateOrigin) topPadDp + 24.dp else topPadDp
                val placedGroups = remember(
                    corridor.approachingBuses,
                    stopPositions,
                    bottomYDp,
                    busMinY,
                ) {
                    groupAndPlaceBusesNonOverlapping(
                        buses = corridor.approachingBuses,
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

                val roadCenterDp = viewportWidthDp * 0.66f
                val roadClearanceDp = 18.dp
                val leftWidth = (roadCenterDp - roadClearanceDp).coerceAtLeast(120.dp)
                val rightStartX = roadCenterDp + roadClearanceDp
                val rightStartXPx = with(density) { rightStartX.roundToPx() }
                val maxBusesInRow = placedGroups.maxOfOrNull { it.buses.size } ?: 1
                val neededBusAreaWidth = (maxBusesInRow * 106).dp + 14.dp
                val virtualWidthDp = maxOf(viewportWidthDp, rightStartX + neededBusAreaWidth)

                LaunchedEffect(trackHeightDp) {
                    verticalScrollState.scrollTo(verticalScrollState.maxValue)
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
                                Row(
                                    modifier = Modifier
                                        .width(leftWidth)
                                        .offset { IntOffset(0, yPx) },
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stop.name,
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
                        Column(
                            modifier = Modifier
                                .width(leftWidth)
                                .offset { IntOffset(0, originYPx) },
                            horizontalAlignment = Alignment.End,
                        ) {
                            Text(
                                text = originName,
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
                                text = "(current location)",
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
                                    text = "No approaching buses",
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
                                        group.buses.forEach { bus ->
                                            key(bus.vehicleId) {
                                                CompactBusIconPill(
                                                    bus = bus,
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

                // Switch Road button pinned at top-right of visible viewport
                if (hasAlternateOrigin) {
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSwitchRoad()
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .widthIn(max = (viewportWidthDp - rightStartX).coerceAtLeast(88.dp)),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SwapHoriz,
                            contentDescription = "Switch Road",
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = "Switch Road",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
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
    beaconPhase: Float,
    isWatched: Boolean,
    onClick: () -> Unit,
) {
    val isStale = bus.lastPingSec > 90
    val (bgColor, borderColor, rippleColor) = when (bus.busType) {
        "blue_electric" -> Triple(ElectricAqua, DeepTealAccent.copy(alpha = 0.55f), DeepTealAccent)
        "green_devi" -> Triple(Celadon, DeepGreenAccent.copy(alpha = 0.55f), DeepGreenAccent)
        "orange_cluster" -> Triple(PinkOrchid, DeepOrchidAccent.copy(alpha = 0.55f), DeepOrchidAccent)
        else -> Triple(SoftCyan, DeepTealAccent.copy(alpha = 0.55f), DeepGreenAccent)
    }

    val etaTag = if (bus.etaMinutes == 0) "DUE" else "${bus.etaMinutes}m"
    val density = LocalDensity.current
    val cornerRadiusPx = with(density) { 14.dp.toPx() }
    val strokePx = with(density) { 1.2.dp.toPx() }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        modifier = Modifier
            .alpha(if (isStale) 0.76f else 1f)
            .drawBehind {
                drawRoundRect(
                    color = borderColor,
                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Stroke(
                        width = strokePx,
                        pathEffect = if (isStale) PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f) else null,
                    ),
                )
            },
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
                    contentDescription = "Alarm active",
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
    buses: List<ApproachingBusDto>,
    rawY: (Double) -> Dp,
    minVerticalGap: Dp,
    minY: Dp,
    maxY: Dp,
): List<PlacedBusGroup> {
    if (buses.isEmpty()) return emptyList()
    val sorted = buses.sortedByDescending { it.distanceKm }

    val initialGroups = mutableListOf<MutableList<ApproachingBusDto>>()
    var currentAnchorY = rawY(sorted.first().distanceKm).coerceIn(minY, maxY)
    initialGroups.add(mutableListOf(sorted.first()))

    for (bus in sorted.drop(1)) {
        val y = rawY(bus.distanceKm).coerceIn(minY, maxY)
        if ((y - currentAnchorY) < minVerticalGap) {
            initialGroups.last().add(bus)
        } else {
            initialGroups.add(mutableListOf(bus))
            currentAnchorY = y
        }
    }

    val finalGroups = mutableListOf<PlacedBusGroup>()
    for (grp in initialGroups) {
        val avgY = (grp.sumOf { rawY(it.distanceKm).value.toDouble() } / grp.size).toFloat().dp.coerceIn(minY, maxY)
        val prev = finalGroups.lastOrNull()
        if (prev != null && (avgY - prev.yDp) < minVerticalGap) {
            val merged = prev.buses + grp
            finalGroups[finalGroups.lastIndex] = PlacedBusGroup(
                id = merged.joinToString("_") { it.vehicleId },
                yDp = prev.yDp,
                buses = merged,
            )
        } else {
            finalGroups.add(
                PlacedBusGroup(
                    id = grp.joinToString("_") { it.vehicleId },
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
            hasAlternateOrigin = true,
            watchedVehicleId = "DL51EV2044",
            onSwitchRoad = {},
            onBusClick = {},
            modifier = Modifier.padding(8.dp),
        )
    }
}

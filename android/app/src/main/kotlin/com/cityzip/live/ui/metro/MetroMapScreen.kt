package com.cityzip.live.ui.metro

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cityzip.live.R
import com.cityzip.live.model.MetroJourneyRouteOptionDto
import com.cityzip.live.model.MetroSchematicLineDto
import com.cityzip.live.model.MetroSchematicResponse
import com.cityzip.live.model.MetroSchematicStationDto
import com.cityzip.live.ui.corridor.MetroStationPickerScreen
import com.cityzip.live.ui.theme.LocalIsDarkTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun parseMetroColor(hex: String, fallback: Color = Color(0xFF0284C7)): Color {
    val clean = hex.trim().removePrefix("#")
    val parsed = clean.toLongOrNull(16) ?: return fallback
    return when (clean.length) {
        6 -> Color(0xFF000000L or parsed)
        8 -> Color(parsed)
        else -> fallback
    }
}

private data class LineLegendItem(
    val lineKey: String,
    val name: String,
    val color: Color,
)

private data class MeasuredStationLabel(
    val station: MetroSchematicStationDto,
    val layout: TextLayoutResult,
    val widthPx: Float,
    val heightPx: Float,
)

@Composable
fun MetroMapScreen(
    state: MetroUiState,
    onSelectLineFilter: (String?) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSelectSearchResult: (MetroSchematicStationDto) -> Unit,
    filterStations: (String) -> List<MetroSchematicStationDto>,
    onStationTap: (String) -> Unit,
    onOpenPlanJourney: () -> Unit,
    onBack: () -> Unit,
) {
    val isDark = LocalIsDarkTheme.current
    var isSearchOpen by remember { mutableStateOf(false) }

    val schematic = state.schematic
    val legendItems = remember(schematic) {
        schematic?.lines
            ?.distinctBy { it.lineKey }
            ?.map { LineLegendItem(it.lineKey, it.name, parseMetroColor(it.colorHex)) }
            .orEmpty()
    }
    val searchHits = remember(state.mapSearchQuery, schematic, isSearchOpen) {
        if (isSearchOpen && state.mapSearchQuery.isNotBlank()) {
            filterStations(state.mapSearchQuery)
        } else {
            emptyList()
        }
    }

    if (isSearchOpen) {
        MetroStationPickerScreen(
            title = stringResource(R.string.picker_find_station),
            query = state.mapSearchQuery,
            allStations = schematic?.stations.orEmpty(),
            filteredStations = searchHits,
            onQueryChanged = onSearchQueryChanged,
            onSelectStation = { st ->
                isSearchOpen = false
                onSearchQueryChanged("")
                onSelectSearchResult(st)
            },
            onBack = {
                onSearchQueryChanged("")
                isSearchOpen = false
            },
        )
        return
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onOpenPlanJourney,
                icon = {
                    Icon(
                        imageVector = Icons.Filled.Route,
                        contentDescription = null,
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.metro_plan_journey_fab),
                        fontWeight = FontWeight.Bold,
                    )
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(if (isDark) Color(0xFF0E111D) else Color(0xFFF4F7FC)),
        ) {
            if (schematic != null && schematic.stations.isNotEmpty()) {
                MetroSchematicCanvas(
                    schematic = schematic,
                    selectedLineKey = state.selectedLineKey,
                    focusStationRequest = state.focusStationRequest,
                    highlightedRoute = null,
                    onStationTap = onStationTap,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (state.isLoadingSchematic) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (state.schematicError != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = state.schematicError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // Top Chrome: Header + Search + Line Color Legend
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.cd_back),
                                )
                            }
                            if (!isSearchOpen) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.metro_map_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(R.string.metro_tap_hint),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { isSearchOpen = true }) {
                                    Icon(
                                        imageVector = Icons.Filled.Search,
                                        contentDescription = stringResource(R.string.metro_search_station_hint),
                                    )
                                }
                            } else {
                                OutlinedTextField(
                                    value = state.mapSearchQuery,
                                    onValueChange = onSearchQueryChanged,
                                    placeholder = { Text(stringResource(R.string.metro_search_station_hint)) },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color.Transparent,
                                        unfocusedBorderColor = Color.Transparent,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = {
                                        onSearchQueryChanged("")
                                        isSearchOpen = false
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.btn_dismiss),
                                    )
                                }
                            }
                        }

                        if (searchHits.isNotEmpty()) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp),
                            ) {
                                items(searchHits, key = { it.stopId }) { st ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                isSearchOpen = false
                                                onSelectSearchResult(st)
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            st.lines.forEach { ln ->
                                                Box(
                                                    modifier = Modifier
                                                        .size(9.dp)
                                                        .clip(CircleShape)
                                                        .background(parseMetroColor(ln.colorHex)),
                                                )
                                            }
                                        }
                                        Text(
                                            text = st.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (st.isInterchange) {
                                            Text(
                                                text = stringResource(R.string.metro_station_interchange),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Colored Lines Legend / Filter Bar
                if (legendItems.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            val allSelected = state.selectedLineKey == null
                            Surface(
                                onClick = { onSelectLineFilter(null) },
                                shape = RoundedCornerShape(16.dp),
                                color = if (allSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                                },
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 2.dp,
                            ) {
                                Text(
                                    text = stringResource(R.string.metro_all_lines),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (allSelected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                        items(legendItems, key = { it.lineKey }) { item ->
                            val selected = state.selectedLineKey == item.lineKey
                            Surface(
                                onClick = { onSelectLineFilter(item.lineKey) },
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) {
                                    item.color
                                } else {
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) item.color else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                shadowElevation = 2.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(if (selected) Color.White else item.color),
                                    )
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MetroSchematicCanvas(
    schematic: MetroSchematicResponse,
    selectedLineKey: String? = null,
    focusStationRequest: Pair<String, Long>? = null,
    highlightedRoute: MetroJourneyRouteOptionDto? = null,
    liveTrainSchematicPos: Pair<Float, Float>? = null,
    passedStationIds: Set<String> = emptySet(),
    onStationTap: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()

    val minZoom = 0.95f
    val maxZoom = 6.8f
    val noMoreZoomText = stringResource(R.string.metro_no_more_zoom)
    val minZoomText = stringResource(R.string.metro_min_zoom_reached)

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1.15f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var hasInitializedCamera by remember { mutableStateOf(false) }
    var zoomLimitMessage by remember { mutableStateOf<String?>(null) }
    var zoomLimitNoticeSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(zoomLimitNoticeSeq) {
        if (zoomLimitNoticeSeq > 0) {
            delay(1500L)
            zoomLimitMessage = null
        }
    }

    val canvasW = schematic.canvasWidth.toFloat().coerceAtLeast(100f)
    val canvasH = schematic.canvasHeight.toFloat().coerceAtLeast(100f)

    fun baseScaleFor(vp: IntSize): Float {
        if (vp.width <= 0 || vp.height <= 0) return 1f
        return min(vp.width / canvasW, vp.height / canvasH) * 0.94f
    }

    fun clampTransform(rawScale: Float, rawPan: Offset, vp: IntSize): Pair<Float, Offset> {
        val clampedScale = rawScale.coerceIn(minZoom, maxZoom)
        if (vp.width <= 0 || vp.height <= 0) return clampedScale to rawPan
        val bs = baseScaleFor(vp)
        val eff = bs * clampedScale
        val mapW = canvasW * eff
        val mapH = canvasH * eff

        // Keep at least ~45% of the map visible in frame; never allow panning out of frame
        val maxPanX = max(vp.width * 0.12f, mapW * 0.5f - vp.width * 0.10f)
        val maxPanY = max(vp.height * 0.12f, mapH * 0.5f - vp.height * 0.10f)
        return clampedScale to Offset(
            x = rawPan.x.coerceIn(-maxPanX, maxPanX),
            y = rawPan.y.coerceIn(-maxPanY, maxPanY),
        )
    }

    fun projectPoint(sx: Float, sy: Float, s: Float, pan: Offset, vp: IntSize): Offset {
        val bs = baseScaleFor(vp)
        val eff = bs * s
        val cx = vp.width * 0.5f + pan.x
        val cy = vp.height * 0.5f + pan.y
        return Offset(
            x = cx + (sx - canvasW * 0.5f) * eff,
            y = cy + (sy - canvasH * 0.5f) * eff,
        )
    }

    fun fitToBoundingBox(points: List<Pair<Float, Float>>, vp: IntSize) {
        if (vp.width <= 0 || vp.height <= 0 || points.isEmpty()) return
        val minX = points.minOf { it.first }
        val maxX = points.maxOf { it.first }
        val minY = points.minOf { it.second }
        val maxY = points.maxOf { it.second }
        val spanX = (maxX - minX).coerceAtLeast(80f)
        val spanY = (maxY - minY).coerceAtLeast(80f)
        val bs = baseScaleFor(vp)
        val targetScale = (min((vp.width * 0.72f) / (spanX * bs), (vp.height * 0.62f) / (spanY * bs)))
            .coerceIn(1.05f, 4.6f)
        val midX = (minX + maxX) * 0.5f
        val midY = (minY + maxY) * 0.5f
        val eff = bs * targetScale
        val rawPan = Offset(
            x = -(midX - canvasW * 0.5f) * eff,
            y = -(midY - canvasH * 0.5f) * eff + vp.height * 0.03f,
        )
        val (cs, cp) = clampTransform(targetScale, rawPan, vp)
        scale = cs
        panOffset = cp
    }

    // Center camera initially or auto-fit when route highlight is passed
    LaunchedEffect(viewportSize, highlightedRoute?.routeId) {
        if (viewportSize.width <= 0 || viewportSize.height <= 0) return@LaunchedEffect
        if (highlightedRoute != null) {
            val pts = highlightedRoute.legs.flatMap { lg ->
                lg.stops.map { it.x.toFloat() to it.y.toFloat() }
            }
            if (pts.isNotEmpty()) {
                fitToBoundingBox(pts, viewportSize)
                hasInitializedCamera = true
                return@LaunchedEffect
            }
        }
        if (!hasInitializedCamera) {
            val (cs, cp) = clampTransform(1.22f, Offset(0f, viewportSize.height * 0.04f), viewportSize)
            scale = cs
            panOffset = cp
            hasInitializedCamera = true
        }
    }

    // Fit line when a line legend chip is selected
    LaunchedEffect(selectedLineKey, viewportSize) {
        if (selectedLineKey != null && viewportSize.width > 0) {
            val lineStations = schematic.stations.filter { st ->
                st.lines.any { it.lineKey == selectedLineKey }
            }
            if (lineStations.isNotEmpty()) {
                fitToBoundingBox(lineStations.map { it.x.toFloat() to it.y.toFloat() }, viewportSize)
            }
        }
    }

    // Jump straight to a searched station
    LaunchedEffect(focusStationRequest, viewportSize) {
        val reqId = focusStationRequest?.first ?: return@LaunchedEffect
        if (viewportSize.width <= 0) return@LaunchedEffect
        val st = schematic.stations.firstOrNull { it.stopId == reqId } ?: return@LaunchedEffect
        val targetScale = max(scale, 3.0f).coerceIn(2.6f, 5.0f)
        val bs = baseScaleFor(viewportSize)
        val eff = bs * targetScale
        val rawPan = Offset(
            x = -(st.x.toFloat() - canvasW * 0.5f) * eff,
            y = -(st.y.toFloat() - canvasH * 0.5f) * eff,
        )
        val (cs, cp) = clampTransform(targetScale, rawPan, viewportSize)
        scale = cs
        panOffset = cp
    }

    val routeStopIds = remember(highlightedRoute) {
        highlightedRoute?.legs
            ?.flatMap { it.stops }
            ?.map { it.stopId }
            ?.toSet()
            .orEmpty()
    }
    val routeStartId = highlightedRoute?.legs?.firstOrNull()?.fromStationId
    val routeEndId = highlightedRoute?.legs?.lastOrNull()?.toStationId

    // Pre-measure all 262 station labels ONCE on schematic load (zero per-frame text allocation)
    val labelStyleBase = remember(isDark) {
        TextStyle(
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isDark) Color(0xFFF1F5F9) else Color(0xFF0F172A),
        )
    }
    val labelStyleBold = remember(isDark) {
        TextStyle(
            fontSize = 11.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (isDark) Color(0xFFFFFFFF) else Color(0xFF0B1324),
        )
    }
    val measuredLabels = remember(schematic, labelStyleBase, labelStyleBold) {
        schematic.stations.map { st ->
            val style = if (st.priorityTier == 1) labelStyleBold else labelStyleBase
            val layout = textMeasurer.measure(text = st.name, style = style, maxLines = 1)
            MeasuredStationLabel(
                station = st,
                layout = layout,
                widthPx = layout.size.width.toFloat(),
                heightPx = layout.size.height.toFloat(),
            )
        }
    }

    // Smooth per-station label opacity array (animated smoothly without Compose recomposition churn)
    val labelAlphas = remember(schematic) { FloatArray(schematic.stations.size) { 0f } }
    var animTick by remember { mutableIntStateOf(0) }

    // Pre-extract line paths in schematic units
    val lineColorMap = remember(schematic) {
        schematic.lines.associate { it.lineKey to parseMetroColor(it.colorHex) }
    }

    // Compute which labels should be visible at current scale/pan without overlapping each other or lines
    val targetVisibleAnchors = remember(
        measuredLabels,
        scale,
        panOffset,
        viewportSize,
        selectedLineKey,
        routeStopIds,
    ) {
        if (viewportSize.width <= 0 || viewportSize.height <= 0) {
            emptyMap()
        } else {
            val vpW = viewportSize.width.toFloat()
            val vpH = viewportSize.height.toFloat()
            val centerScreen = Offset(vpW * 0.5f, vpH * 0.52f)
            val padPx = with(density) { 4.dp.toPx() }
            val dotRadiusCheck = with(density) { 10.dp.toPx() }
            val centerFocusRadius = min(vpW, vpH) * 0.34f

            // Filter stations visible inside viewport + prioritized by tier, route, & center proximity
            val candidates = ArrayList<Triple<Int, Float, Offset>>(72)
            for (i in measuredLabels.indices) {
                val st = measuredLabels[i].station
                val p = projectPoint(st.x.toFloat(), st.y.toFloat(), scale, panOffset, viewportSize)
                if (p.x < -30f || p.x > vpW + 30f || p.y < -20f || p.y > vpH + 20f) continue

                val onRoute = st.stopId in routeStopIds
                val matchesLine = selectedLineKey == null || st.lines.any { it.lineKey == selectedLineKey }
                if (!matchesLine && !onRoute) continue

                val distToCenter = hypot(p.x - centerScreen.x, p.y - centerScreen.y)
                val allowedByZoom = when {
                    onRoute -> st.isInterchange || st.stopId == routeStartId || st.stopId == routeEndId || scale >= 1.5f || distToCenter < centerFocusRadius
                    selectedLineKey != null -> st.priorityTier <= 2 || scale >= 1.4f || distToCenter < centerFocusRadius
                    scale < 1.35f -> st.priorityTier == 1
                    scale < 2.0f -> st.priorityTier <= 2 || (st.priorityTier == 3 && distToCenter < centerFocusRadius * 0.72f)
                    scale < 2.9f -> st.priorityTier <= 2 || distToCenter < centerFocusRadius * 1.15f
                    else -> true
                }
                if (!allowedByZoom) continue

                val routeBoost = if (onRoute) -600f else 0f
                val tierScore = st.priorityTier * 260f
                candidates.add(Triple(i, routeBoost + tierScore + distToCenter * 0.85f, p))
            }
            candidates.sortBy { it.second }
            val topCandidates = if (candidates.size > 68) candidates.subList(0, 68) else candidates

            // Sample nearby station points to ensure labels never cover other station dots
            val visibleDots = ArrayList<Offset>(topCandidates.size * 2)
            for (i in measuredLabels.indices) {
                val st = measuredLabels[i].station
                val p = projectPoint(st.x.toFloat(), st.y.toFloat(), scale, panOffset, viewportSize)
                if (p.x >= -20f && p.x <= vpW + 20f && p.y >= -20f && p.y <= vpH + 20f) {
                    visibleDots.add(p)
                }
            }

            // Sample line points for lightweight label-vs-line avoidance
            val lineSamplePts = ArrayList<Offset>(220)
            for (ln in schematic.lines) {
                if (selectedLineKey != null && ln.lineKey != selectedLineKey) continue
                val step = max(1, ln.points.size / 24)
                var k = 0
                while (k < ln.points.size) {
                    val pt = ln.points[k]
                    if (pt.size >= 2) {
                        val sp = projectPoint(pt[0].toFloat(), pt[1].toFloat(), scale, panOffset, viewportSize)
                        if (sp.x >= 0f && sp.x <= vpW && sp.y >= 0f && sp.y <= vpH) {
                            lineSamplePts.add(sp)
                        }
                    }
                    k += step
                }
            }

            val placedRects = ArrayList<Rect>(48)
            val accepted = HashMap<Int, Int>(48)
            val gap = with(density) { 8.dp.toPx() }
            val anchorOffsets = arrayOf(
                1 to 0, 1 to -1, 0 to -1, -1 to -1,
                -1 to 0, -1 to 1, 0 to 1, 1 to 1,
            )

            for ((idx, _, p) in topCandidates) {
                val m = measuredLabels[idx]
                val pref = m.station.labelAnchor.coerceIn(0, 7)
                // Try preferred anchor first, then E, W, N, S fallbacks
                val tryOrder = intArrayOf(pref, 0, 4, 2, 6)
                var placedBox: Rect? = null
                var chosenAnchor = pref
                for (a in tryOrder) {
                    val (dx, dy) = anchorOffsets[a]
                    val left = when {
                        dx > 0 -> p.x + gap
                        dx < 0 -> p.x - gap - m.widthPx
                        else -> p.x - m.widthPx * 0.5f
                    }
                    val top = when {
                        dy > 0 -> p.y + gap
                        dy < 0 -> p.y - gap - m.heightPx
                        else -> p.y - m.heightPx * 0.5f
                    }
                    if (left < 6f || left + m.widthPx > vpW - 6f || top < 8f || top + m.heightPx > vpH - 8f) {
                        continue
                    }
                    val box = Rect(left, top, left + m.widthPx, top + m.heightPx)
                    val inflated = Rect(
                        box.left - padPx,
                        box.top - padPx,
                        box.right + padPx,
                        box.bottom + padPx,
                    )
                    if (placedRects.any { it.overlaps(inflated) }) continue
                    if (visibleDots.any { d ->
                            hypot(d.x - p.x, d.y - p.y) > 2f &&
                                inflated.contains(Offset(d.x.coerceIn(inflated.left, inflated.right), d.y.coerceIn(inflated.top, inflated.bottom))) &&
                                (d.x in (box.left - dotRadiusCheck)..(box.right + dotRadiusCheck) &&
                                    d.y in (box.top - dotRadiusCheck)..(box.bottom + dotRadiusCheck))
                        }
                    ) {
                        continue
                    }
                    // Soft check against sampled line points (skip if box sits directly across a line)
                    val hitsLine = m.station.priorityTier > 1 && lineSamplePts.any { lp ->
                        lp.x in (box.left + 2f)..(box.right - 2f) &&
                            lp.y in (box.top + 2f)..(box.bottom - 2f)
                    }
                    if (hitsLine) continue

                    placedBox = inflated
                    chosenAnchor = a
                    break
                }
                if (placedBox != null) {
                    placedRects.add(placedBox)
                    accepted[idx] = chosenAnchor
                }
            }
            accepted
        }
    }

    // Smoothly animate alphas toward targetVisibleAnchors
    val lastAcceptedAnchors = remember(schematic) { IntArray(schematic.stations.size) { 0 } }
    LaunchedEffect(targetVisibleAnchors) {
        targetVisibleAnchors.forEach { (idx, anchor) -> lastAcceptedAnchors[idx] = anchor }
        while (true) {
            var anyMoving = false
            for (i in labelAlphas.indices) {
                val target = if (i in targetVisibleAnchors) 1f else 0f
                val curr = labelAlphas[i]
                val diff = target - curr
                if (abs(diff) > 0.02f) {
                    labelAlphas[i] = curr + diff * 0.24f
                    anyMoving = true
                } else if (curr != target) {
                    labelAlphas[i] = target
                }
            }
            animTick++
            if (!anyMoving) break
            withFrameNanos { }
        }
    }

    val canvasBg = if (isDark) Color(0xFF0E111D) else Color(0xFFF4F7FC)
    val casingColor = if (isDark) Color(0xFF0E111D) else Color(0xFFFFFFFF)
    val labelPillBg = if (isDark) Color(0xEA181E30) else Color(0xF5FFFFFF)
    val labelBoxBorder = if (isDark) Color(0xFF475569) else Color(0xFFCBD5E1)
    val labelBorderPx = with(density) { 1.dp.toPx() }
    val renderedLabelRects = remember(schematic) { arrayOfNulls<Rect>(schematic.stations.size) }
    val interchangeBorder = if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val interchangeFill = if (isDark) Color(0xFF151B2E) else Color(0xFFFFFFFF)

    Box(modifier = modifier.background(canvasBg)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { viewportSize = it }
                .pointerInput(schematic, viewportSize) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        if (viewportSize.width <= 0 || viewportSize.height <= 0) return@detectTransformGestures
                        val oldScale = scale
                        val newScaleCandidate = oldScale * zoom
                        val clampedScale = newScaleCandidate.coerceIn(minZoom, maxZoom)
                        if (oldScale >= maxZoom - 0.01f && zoom > 1.02f) {
                            zoomLimitMessage = noMoreZoomText
                            zoomLimitNoticeSeq++
                        } else if (oldScale <= minZoom + 0.01f && zoom < 0.98f) {
                            zoomLimitMessage = minZoomText
                            zoomLimitNoticeSeq++
                        }
                        val factor = if (oldScale > 0f) clampedScale / oldScale else 1f
                        val vpCenter = Offset(viewportSize.width * 0.5f, viewportSize.height * 0.5f)
                        val relCentroid = centroid - vpCenter
                        val newPanCandidate = relCentroid - (relCentroid - panOffset) * factor + pan
                        val (cs, cp) = clampTransform(clampedScale, newPanCandidate, viewportSize)
                        scale = cs
                        panOffset = cp
                    }
                }
                .pointerInput(schematic, viewportSize) {
                    detectTapGestures(
                        onDoubleTap = { tap ->
                            if (viewportSize.width <= 0) return@detectTapGestures
                            val vpCenter = Offset(viewportSize.width * 0.5f, viewportSize.height * 0.5f)
                            val nextScale = if (scale < 2.3f) 2.8f else 1.22f
                            val factor = nextScale / scale
                            val rel = tap - vpCenter
                            val nextPan = if (nextScale <= 1.25f) {
                                Offset(0f, viewportSize.height * 0.04f)
                            } else {
                                rel - (rel - panOffset) * factor
                            }
                            val (cs, cp) = clampTransform(nextScale, nextPan, viewportSize)
                            scale = cs
                            panOffset = cp
                        },
                        onTap = { tap ->
                            if (viewportSize.width <= 0) return@detectTapGestures
                            val boxSlopPx = with(density) { 4.dp.toPx() }
                            for (i in measuredLabels.indices.reversed()) {
                                val rect = renderedLabelRects.getOrNull(i) ?: continue
                                if (labelAlphas.getOrElse(i) { 0f } <= 0.25f) continue
                                if (tap.x in (rect.left - boxSlopPx)..(rect.right + boxSlopPx) &&
                                    tap.y in (rect.top - boxSlopPx)..(rect.bottom + boxSlopPx)
                                ) {
                                    onStationTap(measuredLabels[i].station.stopId)
                                    return@detectTapGestures
                                }
                            }
                            val hitThresholdPx = with(density) { 26.dp.toPx() }
                            var bestStation: MetroSchematicStationDto? = null
                            var bestDist = hitThresholdPx
                            for (st in schematic.stations) {
                                val sp = projectPoint(st.x.toFloat(), st.y.toFloat(), scale, panOffset, viewportSize)
                                val d = hypot(sp.x - tap.x, sp.y - tap.y)
                                if (d < bestDist) {
                                    bestDist = d
                                    bestStation = st
                                }
                            }
                            if (bestStation != null) {
                                onStationTap(bestStation.stopId)
                            }
                        },
                    )
                },
        ) {
            // Read animTick so Canvas redraws smoothly while labels fade
            @Suppress("UNUSED_VARIABLE")
            val frame = animTick

            val baseStrokePx = with(density) { (3.2f + (scale - 1f) * 0.65f).coerceIn(3.2f, 6.2f).dp.toPx() }
            val casingStrokePx = baseStrokePx + with(density) { 2.5.dp.toPx() }
            val hasFilter = selectedLineKey != null || highlightedRoute != null

            // 1. Draw background / dimmed schematic Metro lines
            for (ln in schematic.lines) {
                if (ln.points.size < 2) continue
                val lineColor = lineColorMap[ln.lineKey] ?: Color(0xFF0284C7)
                val isSelectedLine = selectedLineKey == ln.lineKey
                val alpha = when {
                    highlightedRoute != null -> 0.16f
                    selectedLineKey != null && !isSelectedLine -> 0.16f
                    else -> 0.94f
                }

                val path = Path()
                ln.points.forEachIndexed { idx, pt ->
                    if (pt.size < 2) return@forEachIndexed
                    val sp = projectPoint(pt[0].toFloat(), pt[1].toFloat(), scale, panOffset, viewportSize)
                    if (idx == 0) path.moveTo(sp.x, sp.y) else path.lineTo(sp.x, sp.y)
                }
                if (!hasFilter || isSelectedLine) {
                    drawPath(
                        path = path,
                        color = casingColor.copy(alpha = alpha),
                        style = Stroke(width = casingStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                drawPath(
                    path = path,
                    color = lineColor.copy(alpha = alpha),
                    style = Stroke(width = baseStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }

            // 1b. Draw highlighted journey route legs on top if present
            if (highlightedRoute != null) {
                val activeStrokePx = baseStrokePx * 1.45f
                val activeCasingPx = activeStrokePx + with(density) { 3.5.dp.toPx() }
                for (leg in highlightedRoute.legs) {
                    if (leg.schematicPoints.size < 2) continue
                    val legColor = parseMetroColor(leg.colorHex)
                    val path = Path()
                    leg.schematicPoints.forEachIndexed { idx, pt ->
                        if (pt.size < 2) return@forEachIndexed
                        val sp = projectPoint(pt[0].toFloat(), pt[1].toFloat(), scale, panOffset, viewportSize)
                        if (idx == 0) path.moveTo(sp.x, sp.y) else path.lineTo(sp.x, sp.y)
                    }
                    drawPath(
                        path = path,
                        color = casingColor,
                        style = Stroke(width = activeCasingPx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    drawPath(
                        path = path,
                        color = legColor,
                        style = Stroke(width = activeStrokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }

            // 2. Draw station dots & interchange rings
            val regularDotR = with(density) { (3.0f + (scale - 1f) * 0.5f).coerceIn(3.0f, 5.4f).dp.toPx() }
            val interchangeR = regularDotR * 1.55f
            for (st in schematic.stations) {
                val sp = projectPoint(st.x.toFloat(), st.y.toFloat(), scale, panOffset, viewportSize)
                if (sp.x < -20f || sp.x > size.width + 20f || sp.y < -20f || sp.y > size.height + 20f) continue

                val onRoute = st.stopId in routeStopIds
                val active = when {
                    highlightedRoute != null -> onRoute
                    selectedLineKey != null -> st.lines.any { it.lineKey == selectedLineKey }
                    else -> true
                }
                val dotAlpha = if (active) 1f else 0.20f
                val primaryColor = st.lines.firstOrNull()?.let { parseMetroColor(it.colorHex) } ?: Color(0xFF0284C7)

                when {
                    st.stopId == routeStartId -> {
                        val a = if (st.stopId in passedStationIds) 0.45f else 1f
                        drawCircle(color = Color(0xFF16A34A).copy(alpha = a), radius = interchangeR * 1.35f, center = sp)
                        drawCircle(color = Color.White.copy(alpha = a), radius = interchangeR * 0.72f, center = sp)
                    }
                    st.stopId == routeEndId -> {
                        drawCircle(color = Color(0xFFDC2626), radius = interchangeR * 1.35f, center = sp)
                        drawCircle(color = Color.White, radius = interchangeR * 0.72f, center = sp)
                    }
                    st.isInterchange -> {
                        val a = if (st.stopId in passedStationIds) 0.42f else dotAlpha
                        drawCircle(color = interchangeFill.copy(alpha = a), radius = interchangeR, center = sp)
                        drawCircle(
                            color = interchangeBorder.copy(alpha = a),
                            radius = interchangeR,
                            center = sp,
                            style = Stroke(width = with(density) { 2.0.dp.toPx() }),
                        )
                    }
                    else -> {
                        val a = if (st.stopId in passedStationIds) 0.35f else dotAlpha
                        drawCircle(color = casingColor.copy(alpha = a), radius = regularDotR + 1.5f, center = sp)
                        drawCircle(color = primaryColor.copy(alpha = a), radius = regularDotR, center = sp)
                    }
                }
            }

            // 2b. Draw live Metro train marker if active navigation is running
            if (liveTrainSchematicPos != null) {
                val liveSp = projectPoint(
                    liveTrainSchematicPos.first,
                    liveTrainSchematicPos.second,
                    scale,
                    panOffset,
                    viewportSize,
                )
                val outerR = with(density) { 14.dp.toPx() }
                val ringR = with(density) { 9.dp.toPx() }
                val coreR = with(density) { 5.5.dp.toPx() }
                drawCircle(color = Color(0xFF0EA5E9).copy(alpha = 0.25f), radius = outerR, center = liveSp)
                drawCircle(color = Color.White, radius = ringR, center = liveSp)
                drawCircle(color = Color(0xFF0284C7), radius = coreR, center = liveSp)
            }

            // 3. Draw smoothly-fading non-overlapping station names
            val gapPx = with(density) { 8.dp.toPx() }
            val pillPadX = with(density) { 4.dp.toPx() }
            val pillPadY = with(density) { 1.5.dp.toPx() }
            val pillRadius = with(density) { 4.dp.toPx() }
            val anchorOffsets = arrayOf(
                1 to 0, 1 to -1, 0 to -1, -1 to -1,
                -1 to 0, -1 to 1, 0 to 1, 1 to 1,
            )

            for (i in measuredLabels.indices) {
                val alpha = labelAlphas[i]
                if (alpha <= 0.03f) {
                    renderedLabelRects[i] = null
                    continue
                }
                val m = measuredLabels[i]
                val sp = projectPoint(m.station.x.toFloat(), m.station.y.toFloat(), scale, panOffset, viewportSize)
                if (sp.x < -60f || sp.x > size.width + 60f || sp.y < -30f || sp.y > size.height + 30f) {
                    renderedLabelRects[i] = null
                    continue
                }

                val pref = (targetVisibleAnchors[i] ?: lastAcceptedAnchors[i]).coerceIn(0, 7)
                val (dx, dy) = anchorOffsets[pref]
                var left = when {
                    dx > 0 -> sp.x + gapPx
                    dx < 0 -> sp.x - gapPx - m.widthPx
                    else -> sp.x - m.widthPx * 0.5f
                }
                var top = when {
                    dy > 0 -> sp.y + gapPx
                    dy < 0 -> sp.y - gapPx - m.heightPx
                    else -> sp.y - m.heightPx * 0.5f
                }
                left = left.coerceIn(6f, (size.width - m.widthPx - 6f).coerceAtLeast(6f))
                top = top.coerceIn(8f, (size.height - m.heightPx - 8f).coerceAtLeast(8f))

                val boxLeft = left - pillPadX
                val boxTop = top - pillPadY
                val boxW = m.widthPx + pillPadX * 2f
                val boxH = m.heightPx + pillPadY * 2f
                renderedLabelRects[i] = Rect(boxLeft, boxTop, boxLeft + boxW, boxTop + boxH)

                drawRoundRect(
                    color = labelPillBg.copy(alpha = labelPillBg.alpha * alpha),
                    topLeft = Offset(boxLeft, boxTop),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(pillRadius, pillRadius),
                )
                drawRoundRect(
                    color = labelBoxBorder.copy(alpha = 0.85f * alpha),
                    topLeft = Offset(boxLeft, boxTop),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(pillRadius, pillRadius),
                    style = Stroke(width = labelBorderPx),
                )
                drawText(
                    textLayoutResult = m.layout,
                    topLeft = Offset(left, top),
                    alpha = alpha,
                )
            }
        }

        // Bottom-left Zoom Controls
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = 16.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = {
                        if (scale >= maxZoom - 0.01f) {
                            zoomLimitMessage = noMoreZoomText
                            zoomLimitNoticeSeq++
                            return@IconButton
                        }
                        val targetScale = (scale * 1.35f).coerceIn(minZoom, maxZoom)
                        val factor = if (scale > 0f) targetScale / scale else 1f
                        val (cs, cp) = clampTransform(targetScale, panOffset * factor, viewportSize)
                        scale = cs
                        panOffset = cp
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.metro_zoom_in))
                }
                IconButton(
                    onClick = {
                        if (scale <= minZoom + 0.01f) {
                            zoomLimitMessage = minZoomText
                            zoomLimitNoticeSeq++
                            return@IconButton
                        }
                        val targetScale = (scale / 1.35f).coerceIn(minZoom, maxZoom)
                        val factor = if (scale > 0f) targetScale / scale else 1f
                        val (cs, cp) = clampTransform(targetScale, panOffset * factor, viewportSize)
                        scale = cs
                        panOffset = cp
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.metro_zoom_out))
                }
                IconButton(
                    onClick = {
                        scope.launch {
                            if (highlightedRoute != null) {
                                val pts = highlightedRoute.legs.flatMap { lg ->
                                    lg.stops.map { it.x.toFloat() to it.y.toFloat() }
                                }
                                fitToBoundingBox(pts, viewportSize)
                            } else {
                                val (cs, cp) = clampTransform(
                                    1.22f,
                                    Offset(0f, viewportSize.height * 0.04f),
                                    viewportSize,
                                )
                                scale = cs
                                panOffset = cp
                            }
                        }
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(Icons.Filled.MyLocation, contentDescription = stringResource(R.string.metro_reset_view))
                }
            }
        }

        AnimatedVisibility(
            visible = zoomLimitMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.92f),
                shadowElevation = 4.dp,
            ) {
                Text(
                    text = zoomLimitMessage.orEmpty(),
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

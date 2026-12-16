package com.cityzip.live.ui.corridor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.cityzip.live.R
import com.cityzip.live.model.ApproachingBusDto
import com.cityzip.live.model.BusDetailsResponse
import com.cityzip.live.model.RouteActiveVehicleDto
import com.cityzip.live.model.VehicleDetailDto
import com.cityzip.live.ui.theme.DeepGreenAccent
import com.cityzip.live.ui.theme.LocalIsDarkTheme
import kotlin.math.cos
import kotlin.math.sin
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val RM_METRO_LINE_SRC = "rm-metro-lines-src"
private const val RM_METRO_LINE_LAYER = "rm-metro-lines-layer"
private const val RM_METRO_ST_SRC = "rm-metro-st-src"
private const val RM_METRO_ST_LAYER = "rm-metro-st-layer"
private const val RM_ROUTE_SRC = "rm-route-line-src"
private const val RM_ROUTE_LAYER = "rm-route-line-layer"
private const val RM_ROUTE_GLOW_SRC = "rm-route-glow-src"
private const val RM_ROUTE_GLOW_LAYER = "rm-route-glow-layer"
private const val RM_TERMINAL_SRC = "rm-terminal-src"
private const val RM_TERMINAL_RING_LAYER = "rm-terminal-ring-layer"
private const val RM_TERMINAL_DOT_LAYER = "rm-terminal-dot-layer"
private const val RM_BUS_SRC = "rm-buses-src"
private const val RM_BUS_LAYER = "rm-buses-layer"

internal data class RouteMapBusMarker(
    val vehicle: RouteActiveVehicleDto,
    val lat: Double,
    val lon: Double,
    val label: String,
    val iconId: String,
)

internal fun buildRouteMapPolylineSegments(polyline: List<List<Double>>): List<List<Pair<Double, Double>>> {
    val pts = polyline.mapNotNull { pt ->
        val lat = pt.getOrNull(0)
        val lon = pt.getOrNull(1)
        if (lat != null && lon != null && !(lat == 0.0 && lon == 0.0)) {
            lat to lon
        } else {
            null
        }
    }
    return splitPolylineOnJumps(pts)
}

internal fun collectRouteMapBusMarkers(
    routeNumber: String,
    activeVehicles: List<RouteActiveVehicleDto>,
    selectedVehicleId: String?,
): List<RouteMapBusMarker> {
    val seen = mutableListOf<Pair<Double, Double>>()
    val out = mutableListOf<RouteMapBusMarker>()
    activeVehicles.distinctBy { it.vehicleId }.forEach { v ->
        if (v.lat == 0.0 && v.lon == 0.0) return@forEach
        val overlap = seen.count { (pLat, pLon) ->
            kotlin.math.abs(pLat - v.lat) < 0.00018 && kotlin.math.abs(pLon - v.lon) < 0.00018
        }
        seen.add(v.lat to v.lon)
        val (dLat, dLon) = if (overlap == 0) {
            v.lat to v.lon
        } else {
            val angle = overlap * (Math.PI / 3.0)
            val r = 0.00022
            (v.lat + sin(angle) * r) to (v.lon + cos(angle) * r)
        }
        val shortId = v.vehicleId.takeLast(4).ifBlank { v.vehicleId }
        val label = if (shortId.isNotBlank()) "$routeNumber • $shortId" else routeNumber
        val selected = v.vehicleId == selectedVehicleId
        val iconId = "rm_${v.busType}_${routeNumber}_${v.vehicleId}_${if (selected) "s" else "n"}"
        out.add(
            RouteMapBusMarker(
                vehicle = v,
                lat = dLat,
                lon = dLon,
                label = label,
                iconId = iconId,
            )
        )
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteMapScreen(
    state: CorridorUiState,
    onFlipDirection: () -> Unit,
    onRefresh: () -> Unit,
    onToggleMetroOverlay: () -> Unit,
    onBack: () -> Unit,
) {
    val details = state.selectedRouteDetails
    val isDark = LocalIsDarkTheme.current
    val density = LocalDensity.current

    var selectedVehicle by remember(details?.routeId) { mutableStateOf<RouteActiveVehicleDto?>(null) }

    val polylineSegments = remember(details?.polyline) {
        buildRouteMapPolylineSegments(details?.polyline.orEmpty())
    }
    val busMarkers = remember(
        details?.routeNumber,
        details?.activeVehicles,
        state.focusedRouteMapVehicleId,
        selectedVehicle?.vehicleId,
    ) {
        if (details == null) {
            emptyList()
        } else {
            val focusedId = state.focusedRouteMapVehicleId
            val vehiclesToShow = if (focusedId != null) {
                val matched = details.activeVehicles.filter { it.vehicleId == focusedId }
                matched.ifEmpty { details.activeVehicles }
            } else {
                details.activeVehicles
            }
            collectRouteMapBusMarkers(
                routeNumber = details.routeNumber,
                activeVehicles = vehiclesToShow,
                selectedVehicleId = selectedVehicle?.vehicleId,
            )
        }
    }

    val latestSegments by rememberUpdatedState(polylineSegments)
    val latestMarkers by rememberUpdatedState(busMarkers)
    val latestMetro by rememberUpdatedState(state.metroNetwork)
    val latestShowMetro by rememberUpdatedState(state.showMetroOverlayOnMap)
    val latestIsDark by rememberUpdatedState(isDark)
    val latestSelectedId by rememberUpdatedState(selectedVehicle?.vehicleId)
    val latestOnSelectVehicle by rememberUpdatedState<(RouteActiveVehicleDto) -> Unit>({ v ->
        selectedVehicle = v
    })

    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var activeStyleRef by remember { mutableStateOf<Style?>(null) }
    var lastFittedRouteId by remember { mutableStateOf<String?>(null) }

    val styleUrl = if (isDark) OPENFREEMAP_DARK_STYLE else OPENFREEMAP_LIBERTY_STYLE
    val bitmapCache = remember { HashMap<String, Bitmap>() }
    val mapView = rememberManagedMapView(styleUrl = styleUrl, onDisposeExtra = { bitmapCache.clear() })

    fun fitCamera(map: MapLibreMap, animate: Boolean) {
        val pts = buildList {
            latestSegments.forEach { seg ->
                if (seg.size <= 30) {
                    seg.forEach { (lat, lon) -> add(clampLatLngToDelhiNcr(lat, lon)) }
                } else {
                    val step = (seg.size / 25).coerceAtLeast(1)
                    seg.forEachIndexed { idx, (lat, lon) ->
                        if (idx % step == 0 || idx == seg.lastIndex) {
                            add(clampLatLngToDelhiNcr(lat, lon))
                        }
                    }
                }
            }
            latestMarkers.forEach { add(clampLatLngToDelhiNcr(it.lat, it.lon)) }
        }
        val padPx = with(density) { 52.dp.roundToPx() }
        val update = when {
            pts.size >= 2 -> {
                val bounds = LatLngBounds.Builder().includes(pts).build()
                CameraUpdateFactory.newLatLngBounds(bounds, padPx, padPx, padPx, padPx)
            }
            pts.size == 1 -> CameraUpdateFactory.newLatLngZoom(pts.first(), 13.5)
            else -> CameraUpdateFactory.newLatLngZoom(LatLng(28.6139, 77.2090), 11.6)
        }
        if (animate) map.animateCamera(update, 420) else map.moveCamera(update)
    }

    fun syncStyle(style: Style) {
        if (!style.isFullyLoaded) return

        // 0. Metro overlay lines & dots
        val metroNet = latestMetro
        val metroLineFeatures = if (latestShowMetro && metroNet != null) {
            metroNet.lines.mapNotNull { ln ->
                val pts = ln.points.mapNotNull { p -> if (p.size >= 2) Point.fromLngLat(p[1], p[0]) else null }
                if (pts.size < 2) return@mapNotNull null
                Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
                    addStringProperty("color", ln.colorHex)
                }
            }
        } else emptyList()
        val mLineFc = FeatureCollection.fromFeatures(metroLineFeatures)
        val exMLineSrc = style.getSourceAs<GeoJsonSource>(RM_METRO_LINE_SRC)
        if (exMLineSrc != null) exMLineSrc.setGeoJson(mLineFc) else {
            style.addSource(GeoJsonSource(RM_METRO_LINE_SRC, mLineFc))
            style.addLayer(
                LineLayer(RM_METRO_LINE_LAYER, RM_METRO_LINE_SRC).withProperties(
                    PropertyFactory.lineColor(Expression.get("color")),
                    PropertyFactory.lineWidth(2.4f),
                    PropertyFactory.lineOpacity(0.50f),
                )
            )
        }

        val metroStFeatures = if (latestShowMetro && metroNet != null) {
            metroNet.stations.map { st ->
                Feature.fromGeometry(Point.fromLngLat(st.lon, st.lat)).apply {
                    addStringProperty("color", st.lines.firstOrNull()?.colorHex ?: "#0284C7")
                }
            }
        } else emptyList()
        val mStFc = FeatureCollection.fromFeatures(metroStFeatures)
        val exMStSrc = style.getSourceAs<GeoJsonSource>(RM_METRO_ST_SRC)
        if (exMStSrc != null) exMStSrc.setGeoJson(mStFc) else {
            style.addSource(GeoJsonSource(RM_METRO_ST_SRC, mStFc))
            style.addLayer(
                CircleLayer(RM_METRO_ST_LAYER, RM_METRO_ST_SRC).apply {
                    minZoom = 11.5f
                    withProperties(
                        PropertyFactory.circleRadius(3.8f),
                        PropertyFactory.circleColor(Expression.get("color")),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circleStrokeWidth(1.2f),
                    )
                }
            )
        }

        // 1. Selected route polyline
        val routeFeatures = latestSegments.map { seg ->
            val lngLats = seg.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
            Feature.fromGeometry(LineString.fromLngLats(lngLats))
        }
        val routeFc = FeatureCollection.fromFeatures(routeFeatures)
        val exRouteSrc = style.getSourceAs<GeoJsonSource>(RM_ROUTE_SRC)
        val routeLineColor = if (latestIsDark) "#FACC15" else "#2563EB"
        if (exRouteSrc != null) {
            exRouteSrc.setGeoJson(routeFc)
            style.getLayerAs<LineLayer>(RM_ROUTE_LAYER)?.setProperties(
                PropertyFactory.lineColor(routeLineColor),
            )
        } else {
            style.addSource(GeoJsonSource(RM_ROUTE_SRC, routeFc))
            style.addLayer(
                LineLayer(RM_ROUTE_LAYER, RM_ROUTE_SRC).withProperties(
                    PropertyFactory.lineColor(routeLineColor),
                    PropertyFactory.lineWidth(5.0f),
                    PropertyFactory.lineOpacity(0.86f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
        }

        // 1b. Subtle directional white glow layer along route
        if (style.getSourceAs<GeoJsonSource>(RM_ROUTE_GLOW_SRC) == null) {
            style.addSource(GeoJsonSource(RM_ROUTE_GLOW_SRC, FeatureCollection.fromFeatures(emptyList())))
            style.addLayer(
                LineLayer(RM_ROUTE_GLOW_LAYER, RM_ROUTE_GLOW_SRC).withProperties(
                    PropertyFactory.lineColor("#FFFFFF"),
                    PropertyFactory.lineWidth(6.5f),
                    PropertyFactory.lineBlur(3.0f),
                    PropertyFactory.lineOpacity(0.62f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
        }

        // 2. Route start & end terminal dots
        val startPt = latestSegments.firstOrNull()?.firstOrNull()
        val endPt = latestSegments.lastOrNull()?.lastOrNull()
        val terminalFeatures = buildList {
            if (startPt != null) {
                add(
                    Feature.fromGeometry(Point.fromLngLat(startPt.second, startPt.first)).apply {
                        addStringProperty("color", "#15803D")
                    }
                )
            }
            if (endPt != null && endPt != startPt) {
                add(
                    Feature.fromGeometry(Point.fromLngLat(endPt.second, endPt.first)).apply {
                        addStringProperty("color", "#9333EA")
                    }
                )
            }
        }
        val terminalFc = FeatureCollection.fromFeatures(terminalFeatures)
        val exTermSrc = style.getSourceAs<GeoJsonSource>(RM_TERMINAL_SRC)
        if (exTermSrc != null) exTermSrc.setGeoJson(terminalFc) else {
            style.addSource(GeoJsonSource(RM_TERMINAL_SRC, terminalFc))
            style.addLayer(
                CircleLayer(RM_TERMINAL_RING_LAYER, RM_TERMINAL_SRC).withProperties(
                    PropertyFactory.circleRadius(8.5f),
                    PropertyFactory.circleColor("#FFFFFF"),
                )
            )
            style.addLayer(
                CircleLayer(RM_TERMINAL_DOT_LAYER, RM_TERMINAL_SRC).withProperties(
                    PropertyFactory.circleRadius(5.8f),
                    PropertyFactory.circleColor(Expression.get("color")),
                )
            )
        }

        // 3. Route live buses only
        val busFeatures = latestMarkers.map { item ->
            val v = item.vehicle
            val selected = v.vehicleId == latestSelectedId
            if (style.getImage(item.iconId) == null) {
                val bmp = bitmapCache.getOrPut(item.iconId) {
                    val fillHex = when (v.busType) {
                        "blue_electric" -> "#8EECF5"
                        "orange_cluster" -> "#FDBA74"
                        "green_devi" -> "#B9FBC0"
                        else -> "#98F5E1"
                    }
                    createMapPointerPillBitmap(
                        label = item.label,
                        fillHex = fillHex,
                        borderHex = if (selected) "#FACC15" else "#0F172A",
                        strokeDp = if (selected) 2.8f else 1.7f,
                        densityScale = density.density,
                    )
                }
                style.addImage(item.iconId, bmp)
            }
            Feature.fromGeometry(Point.fromLngLat(item.lon, item.lat)).apply {
                addStringProperty("vehicle_id", v.vehicleId)
                addStringProperty("icon_id", item.iconId)
            }
        }
        val busFc = FeatureCollection.fromFeatures(busFeatures)
        val exBusSrc = style.getSourceAs<GeoJsonSource>(RM_BUS_SRC)
        if (exBusSrc != null) exBusSrc.setGeoJson(busFc) else {
            style.addSource(GeoJsonSource(RM_BUS_SRC, busFc))
            style.addLayer(
                SymbolLayer(RM_BUS_LAYER, RM_BUS_SRC).withProperties(
                    PropertyFactory.iconImage(Expression.get("icon_id")),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                )
            )
        }
    }

    LaunchedEffect(styleUrl, mapLibreRef) {
        val map = mapLibreRef ?: return@LaunchedEffect
        activeStyleRef = null
        map.setStyle(Style.Builder().fromUri(styleUrl)) { loadedStyle ->
            activeStyleRef = loadedStyle
            syncStyle(loadedStyle)
        }
    }

    LaunchedEffect(
        details?.routeId,
        polylineSegments,
        busMarkers,
        selectedVehicle,
        state.metroNetwork,
        state.showMetroOverlayOnMap,
        activeStyleRef,
    ) {
        val style = activeStyleRef ?: return@LaunchedEffect
        syncStyle(style)
        val map = mapLibreRef
        val routeId = details?.routeId
        if (map != null && routeId != null && routeId != lastFittedRouteId && (polylineSegments.isNotEmpty() || busMarkers.isNotEmpty())) {
            fitCamera(map, animate = lastFittedRouteId != null)
            lastFittedRouteId = routeId
        }
    }

    // Subtle moving white glow along route direction (origin -> destination)
    LaunchedEffect(polylineSegments, activeStyleRef) {
        val style = activeStyleRef ?: return@LaunchedEffect
        val flatPts = polylineSegments.flatten()
        if (flatPts.size < 2) {
            style.getSourceAs<GeoJsonSource>(RM_ROUTE_GLOW_SRC)
                ?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return@LaunchedEffect
        }
        val cumDist = DoubleArray(flatPts.size)
        for (i in 1 until flatPts.size) {
            val (lat0, lon0) = flatPts[i - 1]
            val (lat1, lon1) = flatPts[i]
            val dx = (lon1 - lon0) * 97_800.0
            val dy = (lat1 - lat0) * 111_132.0
            cumDist[i] = cumDist[i - 1] + kotlin.math.hypot(dx, dy)
        }
        val totalLen = cumDist.last()
        if (totalLen <= 10.0) return@LaunchedEffect

        val windowLen = (totalLen * 0.08).coerceIn(120.0, 900.0)
        var progress = 0.0
        while (true) {
            val head = progress * (totalLen + windowLen)
            val tail = (head - windowLen).coerceAtLeast(0.0)
            val clampedHead = head.coerceAtMost(totalLen)
            val slicePts = mutableListOf<Point>()
            if (clampedHead > tail + 1.0) {
                for (i in 0 until flatPts.size - 1) {
                    val d0 = cumDist[i]
                    val d1 = cumDist[i + 1]
                    if (d1 < tail || d0 > clampedHead) continue
                    val span = (d1 - d0).coerceAtLeast(1e-6)
                    val p0 = flatPts[i]
                    val p1 = flatPts[i + 1]
                    if (slicePts.isEmpty()) {
                        val tStart = ((tail - d0) / span).coerceIn(0.0, 1.0)
                        val sLat = p0.first + tStart * (p1.first - p0.first)
                        val sLon = p0.second + tStart * (p1.second - p0.second)
                        slicePts.add(Point.fromLngLat(sLon, sLat))
                    }
                    val tEnd = ((clampedHead - d0) / span).coerceIn(0.0, 1.0)
                    val eLat = p0.first + tEnd * (p1.first - p0.first)
                    val eLon = p0.second + tEnd * (p1.second - p0.second)
                    slicePts.add(Point.fromLngLat(eLon, eLat))
                }
            }
            val fc = if (slicePts.size >= 2) {
                FeatureCollection.fromFeatures(listOf(Feature.fromGeometry(LineString.fromLngLats(slicePts))))
            } else {
                FeatureCollection.fromFeatures(emptyList())
            }
            if (style.isFullyLoaded) {
                style.getSourceAs<GeoJsonSource>(RM_ROUTE_GLOW_SRC)?.setGeoJson(fc)
            }
            progress += 0.011
            if (progress > 1.0) progress = 0.0
            kotlinx.coroutines.delay(33L)
        }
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
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }
                        Column {
                            Text(
                                text = details?.let { "Route ${it.routeNumber}" }
                                    ?: stringResource(R.string.route_search_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                            )
                            if (details != null) {
                                Text(
                                    text = "${details.firstStopName} → ${details.lastStopName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!details?.reverseRouteId.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = onFlipDirection,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SwapHoriz,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.route_flip_dir),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                        IconButton(onClick = onRefresh) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.cd_refresh),
                            )
                        }
                    }
                }
                if (state.isLoadingRouteDetails) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            AndroidView(
                factory = {
                    mapView.apply {
                        getMapAsync { map ->
                            mapLibreRef = map
                            configureDelhiNcrMap(map)
                            map.uiSettings.isRotateGesturesEnabled = false
                            map.uiSettings.isTiltGesturesEnabled = false
                            map.uiSettings.isAttributionEnabled = false
                            map.uiSettings.isLogoEnabled = false

                            map.setStyle(Style.Builder().fromUri(styleUrl)) { loadedStyle ->
                                activeStyleRef = loadedStyle
                                syncStyle(loadedStyle)
                                fitCamera(map, animate = false)
                                lastFittedRouteId = details?.routeId
                            }

                            map.addOnMapClickListener { latLng ->
                                val screenPt = map.projection.toScreenLocation(latLng)
                                val hits = map.queryRenderedFeatures(screenPt, RM_BUS_LAYER)
                                val vid = hits.firstOrNull()?.getStringProperty("vehicle_id")
                                if (vid != null) {
                                    val tapped = latestMarkers.firstOrNull { it.vehicle.vehicleId == vid }?.vehicle
                                    if (tapped != null) {
                                        latestOnSelectVehicle(tapped)
                                        return@addOnMapClickListener true
                                    }
                                }
                                false
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Live route bus count badge (TopStart)
            if (details != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DirectionsBus,
                            contentDescription = null,
                            tint = DeepGreenAccent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (busMarkers.isNotEmpty()) {
                                stringResource(R.string.route_map_live_count, details.routeNumber, busMarkers.size)
                            } else {
                                stringResource(R.string.route_map_no_live, details.routeNumber)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Metro overlay toggle (TopEnd)
            if (state.metroNetwork != null && state.metroNetwork.stations.isNotEmpty()) {
                Surface(
                    onClick = onToggleMetroOverlay,
                    shape = RoundedCornerShape(14.dp),
                    color = if (state.showMetroOverlayOnMap) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.95f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (state.showMetroOverlayOnMap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DirectionsSubway,
                            contentDescription = null,
                            tint = if (state.showMetroOverlayOnMap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = stringResource(R.string.map_metro_toggle),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Bottom-left provider attribution
            MapAttributionBadge(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 10.dp),
            )

            // Re-center FAB
            FloatingActionButton(
                onClick = { mapLibreRef?.let { fitCamera(it, animate = true) } },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 3.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(14.dp)
                    .size(46.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.MyLocation,
                    contentDescription = stringResource(R.string.cd_center_map),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }

    val tapped = selectedVehicle
    if (tapped != null && details != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val asApproaching = ApproachingBusDto(
            vehicleId = tapped.vehicleId,
            routeId = details.routeId,
            routeNumber = details.routeNumber,
            agencyId = details.agencyId,
            busType = tapped.busType,
            busTypeLabel = tapped.busTypeLabel,
            isAc = tapped.isAc,
            fuelType = tapped.fuelType,
            headsign = details.headsign,
            lastStopName = details.lastStopName,
            destinationStopName = details.lastStopName,
            distanceKm = 0.0,
            etaMinutes = 0,
            nearStop = tapped.currentStopName,
            lastPingSec = tapped.lastPingSec,
            isElectric = tapped.fuelType.equals("Electric", ignoreCase = true),
            lat = tapped.lat,
            lon = tapped.lon,
        )
        val sheetDetails = details.copy(
            vehicle = VehicleDetailDto(
                vehicleId = tapped.vehicleId,
                isElectric = tapped.fuelType.equals("Electric", ignoreCase = true),
                busType = tapped.busType,
                busTypeLabel = tapped.busTypeLabel,
                isAc = tapped.isAc,
                fuelType = tapped.fuelType,
                currentStopName = tapped.currentStopName,
                currentStopSequence = tapped.currentStopSequence,
                lastPingSec = tapped.lastPingSec,
                expectedCurrentStopName = tapped.currentStopName,
                expectedCurrentStopSequence = tapped.currentStopSequence,
            )
        )
        ModalBottomSheet(
            onDismissRequest = { selectedVehicle = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            BusDetailsSheetContent(
                bus = asApproaching,
                details = sheetDetails,
                originName = details.firstStopName,
                destName = details.lastStopName,
                isLoading = false,
                error = null,
                watchedAlarm = null,
                useExpectedBusLocation = false,
                onToggleAlarm = { _ -> },
                showAlarmButton = false,
                showEtaToStop = false,
            )
        }
    }
}

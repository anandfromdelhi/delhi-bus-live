package com.delhibus.live.ui.corridor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.delhibus.live.R
import com.delhibus.live.currentLanguageTag
import com.delhibus.live.model.ApproachingBusDto
import com.delhibus.live.model.CorridorsResponse
import com.delhibus.live.telemetry.TelemetryManager
import com.delhibus.live.ui.theme.DeepGreenAccent
import com.delhibus.live.ui.theme.LocalIsDarkTheme
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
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

internal const val OPENFREEMAP_LIBERTY_STYLE = "https://tiles.openfreemap.org/styles/liberty"
internal const val OPENFREEMAP_DARK_STYLE = "https://tiles.openfreemap.org/styles/dark"

private const val CORRIDOR_SOURCE_ID = "dbl-corridors-src"
private const val CORRIDOR_LAYER_ID = "dbl-corridors-layer"
private const val ORIGIN_SOURCE_ID = "dbl-origin-src"
private const val ORIGIN_RING_LAYER_ID = "dbl-origin-ring-layer"
private const val ORIGIN_DOT_LAYER_ID = "dbl-origin-dot-layer"
private const val ORIGIN_LABEL_LAYER_ID = "dbl-origin-label-layer"
private const val ORIGIN_LABEL_IMAGE_ID = "dbl-origin-label-img"
private const val BUS_SOURCE_ID = "dbl-buses-src"
private const val BUS_LAYER_ID = "dbl-buses-layer"

private const val DELHI_DEFAULT_LAT = 28.6139
private const val DELHI_DEFAULT_LON = 77.2090

internal data class MapBusMarkerItem(
    val bus: ApproachingBusDto,
    val effectiveEtaMinutes: Int,
    val lat: Double,
    val lon: Double,
    val iconId: String,
)

internal fun resolveBusMapCoordinates(
    bus: ApproachingBusDto,
    useExpectedLocation: Boolean,
): Pair<Double, Double>? {
    val rawLat = if (useExpectedLocation) bus.expectedLat ?: bus.lat else bus.lat
    val rawLon = if (useExpectedLocation) bus.expectedLon ?: bus.lon else bus.lon
    if (rawLat == null || rawLon == null) return null
    if (rawLat == 0.0 && rawLon == 0.0) return null
    return rawLat to rawLon
}

internal fun collectMapBusMarkers(
    corridors: CorridorsResponse,
    useExpectedLocation: Boolean,
    watchedVehicleId: String?,
    extraElapsedSec: Int = 0,
    langTag: String = "en",
): List<MapBusMarkerItem> {
    val uniqueBuses = LinkedHashMap<String, ApproachingBusDto>()
    corridors.corridors.forEach { road ->
        road.approachingBuses.forEach { bus ->
            uniqueBuses.putIfAbsent(bus.vehicleId, bus)
        }
    }

    val seenPositions = mutableListOf<Pair<Double, Double>>()
    val out = mutableListOf<MapBusMarkerItem>()

    uniqueBuses.values.forEach { bus ->
        val coords = resolveBusMapCoordinates(bus, useExpectedLocation) ?: return@forEach
        val effView = resolveEffectiveBusView(
            bus = bus,
            useExpectedLocation = useExpectedLocation,
            extraElapsedSec = extraElapsedSec,
        )

        // Offset slightly if multiple buses overlap at the exact same GPS coordinate
        val overlapCount = seenPositions.count { (pLat, pLon) ->
            kotlin.math.abs(pLat - coords.first) < 0.00018 &&
                kotlin.math.abs(pLon - coords.second) < 0.00018
        }
        seenPositions.add(coords)
        val (displayLat, displayLon) = if (overlapCount == 0) {
            coords
        } else {
            val angle = overlapCount * (Math.PI / 3.0)
            val radiusDeg = 0.00022
            (coords.first + sin(angle) * radiusDeg) to (coords.second + cos(angle) * radiusDeg)
        }

        val watched = bus.vehicleId == watchedVehicleId
        val etaKey = effView.etaMinutes.coerceAtLeast(0)
        val iconId = "bus_${bus.busType}_${bus.routeNumber}_${etaKey}_${if (watched) "w" else "n"}_$langTag"

        out.add(
            MapBusMarkerItem(
                bus = bus,
                effectiveEtaMinutes = etaKey,
                lat = displayLat,
                lon = displayLon,
                iconId = iconId,
            )
        )
    }

    return out
}

private const val MAX_POLYLINE_JUMP_METERS = 5000.0

private fun approxSegmentMeters(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
    val dLatM = (b.first - a.first) * 111_320.0
    val meanLatRad = Math.toRadians((a.first + b.first) * 0.5)
    val dLonM = (b.second - a.second) * 111_320.0 * cos(meanLatRad)
    return kotlin.math.hypot(dLatM, dLonM)
}

internal fun splitPolylineOnJumps(
    pts: List<Pair<Double, Double>>,
    maxJumpMeters: Double = MAX_POLYLINE_JUMP_METERS,
): List<List<Pair<Double, Double>>> {
    if (pts.size < 2) return emptyList()
    val segments = mutableListOf<List<Pair<Double, Double>>>()
    var current = mutableListOf(pts.first())
    for (i in 1 until pts.size) {
        val next = pts[i]
        if (approxSegmentMeters(current.last(), next) > maxJumpMeters) {
            if (current.size >= 2) segments.add(current)
            current = mutableListOf(next)
        } else {
            current.add(next)
        }
    }
    if (current.size >= 2) segments.add(current)
    return segments
}

internal fun buildCorridorMapPolylines(corridors: CorridorsResponse): List<List<Pair<Double, Double>>> {
    val origin = corridors.origin
    return corridors.corridors.flatMap { road ->
        val shapeLines = road.corridorPolylines.flatMap { poly ->
            val pts = poly.mapNotNull { pt ->
                val lat = pt.getOrNull(0)
                val lon = pt.getOrNull(1)
                if (lat != null && lon != null && !(lat == 0.0 && lon == 0.0)) {
                    lat to lon
                } else {
                    null
                }
            }
            splitPolylineOnJumps(pts)
        }
        if (shapeLines.isNotEmpty()) {
            return@flatMap shapeLines
        }

        // Never connect merged stops across multiple routes/branches (causes zig-zags)
        if (road.routeIds.size > 1) {
            return@flatMap emptyList()
        }

        // Single-route legacy fallback when backend omits corridor_polylines
        val pts = road.corridorStops
            .sortedByDescending { it.distanceKm }
            .mapNotNull { stop ->
                val sLat = stop.lat
                val sLon = stop.lon
                if (sLat != null && sLon != null && !(sLat == 0.0 && sLon == 0.0)) {
                    sLat to sLon
                } else {
                    null
                }
            }
            .toMutableList()
        if (origin != null && !(origin.lat == 0.0 && origin.lon == 0.0)) {
            pts.add(origin.lat to origin.lon)
        }
        splitPolylineOnJumps(pts)
    }
}

@Composable
internal fun rememberManagedMapView(
    styleUrl: String,
    onDisposeExtra: () -> Unit = {},
): MapView {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current

    remember(context) {
        MapLibre.getInstance(context.applicationContext)
    }

    LaunchedEffect(styleUrl) {
        DelhiNcrMapCache.ensureCached(
            context = context,
            styleUrl = styleUrl,
            pixelRatio = density.density,
        )
    }

    val mapView = remember {
        MapView(context).apply {
            onCreate(Bundle())
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            mapView.onStart()
        }
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            mapView.onResume()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
            onDisposeExtra()
        }
    }
    return mapView
}

@Composable
fun DelhiMapTrackView(
    corridors: CorridorsResponse,
    destDisplay: String,
    watchedVehicleId: String?,
    useExpectedBusLocation: Boolean,
    lastPollWallMs: Long,
    onBusClick: (ApproachingBusDto) -> Unit,
    onStartJourneyClick: () -> Unit,
    onBuyTicketClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val density = LocalDensity.current
    val context = LocalContext.current
    val langTag = context.currentLanguageTag()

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

    val totalApproachingCount = remember(corridors) {
        corridors.corridors.flatMap { it.approachingBuses }.distinctBy { it.vehicleId }.size
    }
    val mapBuses = remember(corridors, useExpectedBusLocation, watchedVehicleId, extraElapsedSec, langTag) {
        collectMapBusMarkers(
            corridors = corridors,
            useExpectedLocation = useExpectedBusLocation,
            watchedVehicleId = watchedVehicleId,
            extraElapsedSec = extraElapsedSec,
            langTag = langTag,
        )
    }
    val corridorPolylines = remember(corridors) {
        buildCorridorMapPolylines(corridors)
    }

    val latestBuses by rememberUpdatedState(mapBuses)
    val latestOnBusClick by rememberUpdatedState(onBusClick)
    val latestCorridors by rememberUpdatedState(corridors)
    val latestPolylines by rememberUpdatedState(corridorPolylines)
    val latestIsDark by rememberUpdatedState(isDark)

    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var activeStyleRef by remember { mutableStateOf<Style?>(null) }
    var hasFittedInitialCamera by remember { mutableStateOf(false) }

    val styleUrl = if (isDark) OPENFREEMAP_DARK_STYLE else OPENFREEMAP_LIBERTY_STYLE
    val bitmapCache = remember { HashMap<String, Bitmap>() }
    val mapView = rememberManagedMapView(
        styleUrl = styleUrl,
        onDisposeExtra = { bitmapCache.clear() },
    )

    fun fitCameraToScene(map: MapLibreMap, animate: Boolean) {
        val origin = latestCorridors.origin
        val points = buildList {
            if (origin != null && !(origin.lat == 0.0 && origin.lon == 0.0)) {
                add(clampLatLngToDelhiNcr(origin.lat, origin.lon))
            }
            latestBuses.forEach { add(clampLatLngToDelhiNcr(it.lat, it.lon)) }
        }
        val padPx = with(density) { 56.dp.roundToPx() }
        val update = when {
            points.size >= 2 -> {
                val bounds = LatLngBounds.Builder().includes(points).build()
                CameraUpdateFactory.newLatLngBounds(bounds, padPx, padPx, padPx, padPx)
            }
            points.size == 1 -> {
                CameraUpdateFactory.newLatLngZoom(points.first(), 14.3)
            }
            else -> {
                CameraUpdateFactory.newLatLngZoom(LatLng(DELHI_DEFAULT_LAT, DELHI_DEFAULT_LON), 11.6)
            }
        }
        if (animate) {
            map.animateCamera(update, 480)
        } else {
            map.moveCamera(update)
        }
    }

    fun syncMapStyleData(style: Style) {
        if (!style.isFullyLoaded) return

        // 1. Corridor polylines
        val lineFeatures = latestPolylines.map { pts ->
            val lngLats = pts.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
            Feature.fromGeometry(LineString.fromLngLats(lngLats))
        }
        val corridorFc = FeatureCollection.fromFeatures(lineFeatures)
        val existingCorridorSrc = style.getSourceAs<GeoJsonSource>(CORRIDOR_SOURCE_ID)
        if (existingCorridorSrc != null) {
            existingCorridorSrc.setGeoJson(corridorFc)
        } else {
            style.addSource(GeoJsonSource(CORRIDOR_SOURCE_ID, corridorFc))
            val lineColor = if (latestIsDark) "#90DBF4" else "#3A60A8"
            style.addLayer(
                LineLayer(CORRIDOR_LAYER_ID, CORRIDOR_SOURCE_ID).withProperties(
                    PropertyFactory.lineColor(lineColor),
                    PropertyFactory.lineWidth(4.5f),
                    PropertyFactory.lineOpacity(0.58f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
        }

        // 2. Origin stop pin
        val origin = latestCorridors.origin
        val originFc = if (origin != null && !(origin.lat == 0.0 && origin.lon == 0.0)) {
            FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(origin.lon, origin.lat)))
        } else {
            FeatureCollection.fromFeatures(emptyList())
        }
        val originLabelImgId = "${ORIGIN_LABEL_IMAGE_ID}_${context.currentLanguageTag()}"
        if (style.getImage(originLabelImgId) == null) {
            style.addImage(
                originLabelImgId,
                createMapTextBadgeBitmap(
                    label = context.getString(R.string.map_pin_your_stop),
                    fillHex = "#15803D",
                    textHex = "#FFFFFF",
                    borderHex = "#FFFFFF",
                    densityScale = density.density,
                ),
            )
        }
        val existingOriginSrc = style.getSourceAs<GeoJsonSource>(ORIGIN_SOURCE_ID)
        if (existingOriginSrc != null) {
            existingOriginSrc.setGeoJson(originFc)
            style.getLayerAs<SymbolLayer>(ORIGIN_LABEL_LAYER_ID)?.setProperties(
                PropertyFactory.iconImage(originLabelImgId),
            )
        } else {
            style.addSource(GeoJsonSource(ORIGIN_SOURCE_ID, originFc))
            style.addLayer(
                CircleLayer(ORIGIN_RING_LAYER_ID, ORIGIN_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(10f),
                    PropertyFactory.circleColor("#FFFFFF"),
                )
            )
            style.addLayer(
                CircleLayer(ORIGIN_DOT_LAYER_ID, ORIGIN_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(7f),
                    PropertyFactory.circleColor("#15803D"),
                )
            )
            style.addLayer(
                SymbolLayer(ORIGIN_LABEL_LAYER_ID, ORIGIN_SOURCE_ID).withProperties(
                    PropertyFactory.iconImage(originLabelImgId),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    PropertyFactory.iconOffset(arrayOf(0f, -13f)),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                )
            )
        }

        // 3. Approaching destination-filtered bus pills
        val dueLabel = context.getString(R.string.eta_due)
        val busFeatures = latestBuses.map { item ->
            if (style.getImage(item.iconId) == null) {
                val bmp = bitmapCache.getOrPut(item.iconId) {
                    val etaText = if (item.effectiveEtaMinutes == 0) {
                        dueLabel
                    } else {
                        context.getString(R.string.eta_min_short, item.effectiveEtaMinutes)
                    }
                    createBusPinBitmap(
                        routeNumber = item.bus.routeNumber,
                        busType = item.bus.busType,
                        etaText = etaText,
                        isWatched = item.bus.vehicleId == watchedVehicleId,
                        densityScale = density.density,
                    )
                }
                style.addImage(item.iconId, bmp)
            }
            Feature.fromGeometry(Point.fromLngLat(item.lon, item.lat)).apply {
                addStringProperty("vehicle_id", item.bus.vehicleId)
                addStringProperty("icon_id", item.iconId)
            }
        }
        val busFc = FeatureCollection.fromFeatures(busFeatures)
        val existingBusSrc = style.getSourceAs<GeoJsonSource>(BUS_SOURCE_ID)
        if (existingBusSrc != null) {
            existingBusSrc.setGeoJson(busFc)
        } else {
            style.addSource(GeoJsonSource(BUS_SOURCE_ID, busFc))
            style.addLayer(
                SymbolLayer(BUS_LAYER_ID, BUS_SOURCE_ID).withProperties(
                    PropertyFactory.iconImage(Expression.get("icon_id")),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                )
            )
        }
    }

    // Re-apply OpenFreeMap style when theme changes
    LaunchedEffect(styleUrl, mapLibreRef) {
        val map = mapLibreRef ?: return@LaunchedEffect
        activeStyleRef = null
        map.setStyle(Style.Builder().fromUri(styleUrl)) { loadedStyle ->
            activeStyleRef = loadedStyle
            syncMapStyleData(loadedStyle)
        }
    }

    // Update GeoJSON sources whenever live buses/corridors update
    LaunchedEffect(mapBuses, corridorPolylines, corridors.origin, activeStyleRef, langTag) {
        val style = activeStyleRef ?: return@LaunchedEffect
        syncMapStyleData(style)
        val map = mapLibreRef
        if (map != null && !hasFittedInitialCamera && (mapBuses.isNotEmpty() || corridors.origin != null)) {
            fitCameraToScene(map, animate = false)
            hasFittedInitialCamera = true
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            AndroidView(
                factory = {
                    mapView.apply {
                        addOnDidFailLoadingMapListener { errorMsg ->
                            TelemetryManager.recordNonFatal(
                                errorType = "MapLibreLoadError",
                                errorMessage = errorMsg.orEmpty(),
                                screen = "MAIN_TRACK_MAP",
                            )
                        }
                        getMapAsync { map ->
                            mapLibreRef = map
                            configureDelhiNcrMap(map)
                            map.uiSettings.isRotateGesturesEnabled = false
                            map.uiSettings.isTiltGesturesEnabled = false
                            map.uiSettings.isAttributionEnabled = false
                            map.uiSettings.isLogoEnabled = false

                            map.setStyle(Style.Builder().fromUri(styleUrl)) { loadedStyle ->
                                activeStyleRef = loadedStyle
                                syncMapStyleData(loadedStyle)
                                fitCameraToScene(map, animate = false)
                                hasFittedInitialCamera = true
                            }

                            map.addOnMapClickListener { latLng ->
                                val screenPt = map.projection.toScreenLocation(latLng)
                                val hits = map.queryRenderedFeatures(screenPt, BUS_LAYER_ID)
                                val vid = hits.firstOrNull()?.getStringProperty("vehicle_id")
                                if (vid != null) {
                                    val tappedBus = latestBuses.firstOrNull { it.bus.vehicleId == vid }?.bus
                                    if (tappedBus != null) {
                                        latestOnBusClick(tappedBus)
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

            // Floating status badge (shows destination-filtered live bus count)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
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
                    val summaryText = when {
                        mapBuses.isNotEmpty() -> stringResource(R.string.map_badge_approaching, mapBuses.size, destDisplay)
                        totalApproachingCount > 0 -> stringResource(R.string.map_badge_pending, totalApproachingCount)
                        else -> stringResource(R.string.map_badge_none, destDisplay)
                    }
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Re-center FAB
            FloatingActionButton(
                onClick = {
                    mapLibreRef?.let { fitCameraToScene(it, animate = true) }
                },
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

        StartJourneyFooter(
            onStartJourneyClick = onStartJourneyClick,
            onBuyTicketClick = onBuyTicketClick,
        )
    }
}

internal fun createMapTextBadgeBitmap(
    label: String,
    fillHex: String,
    textHex: String,
    borderHex: String,
    densityScale: Float,
): Bitmap {
    val d = densityScale.coerceIn(1.5f, 4f)
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor(textHex)
        textSize = 10.5f * d
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val textW = textPaint.measureText(label)
    val padH = 8f * d
    val boxW = (textW + padH * 2f).toInt().coerceAtLeast(1)
    val boxH = (20f * d).toInt().coerceAtLeast(1)
    val bmp = Bitmap.createBitmap(boxW, boxH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor(fillHex)
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor(borderHex)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * d
    }
    val rect = RectF(1f * d, 1f * d, boxW - 1f * d, boxH - 1f * d)
    canvas.drawRoundRect(rect, 7f * d, 7f * d, bgPaint)
    canvas.drawRoundRect(rect, 7f * d, 7f * d, borderPaint)
    val textY = boxH * 0.5f - (textPaint.descent() + textPaint.ascent()) * 0.5f
    canvas.drawText(label, boxW * 0.5f, textY, textPaint)
    return bmp
}

internal fun createMapPointerPillBitmap(
    label: String,
    fillHex: String,
    borderHex: String,
    strokeDp: Float,
    densityScale: Float,
): Bitmap {
    val d = densityScale.coerceIn(1.5f, 4f)
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#0F172A")
        textSize = 12f * d
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    val textW = textPaint.measureText(label)
    val padH = 9f * d
    val pillH = 26f * d
    val pointerH = 6f * d
    val w = (textW + padH * 2f + 4f * d).toInt().coerceAtLeast(1)
    val h = (pillH + pointerH + 3f * d).toInt().coerceAtLeast(1)

    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor(fillHex)
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor(borderHex)
        style = Paint.Style.STROKE
        strokeWidth = strokeDp * d
    }

    val inset = 1.5f * d
    val rect = RectF(inset, inset, w - inset, pillH)
    val radius = 9f * d
    canvas.drawRoundRect(rect, radius, radius, bgPaint)
    canvas.drawRoundRect(rect, radius, radius, borderPaint)

    val cx = w * 0.5f
    val tipPath = Path().apply {
        moveTo(cx - 5f * d, pillH - 1f * d)
        lineTo(cx, pillH + pointerH)
        lineTo(cx + 5f * d, pillH - 1f * d)
        close()
    }
    canvas.drawPath(tipPath, bgPaint)
    canvas.drawLine(cx - 5f * d, pillH, cx, pillH + pointerH, borderPaint)
    canvas.drawLine(cx, pillH + pointerH, cx + 5f * d, pillH, borderPaint)

    val textY = (pillH + inset) * 0.5f - (textPaint.descent() + textPaint.ascent()) * 0.5f
    canvas.drawText(label, cx, textY, textPaint)
    return bmp
}

private fun createBusPinBitmap(
    routeNumber: String,
    busType: String,
    etaText: String,
    isWatched: Boolean,
    densityScale: Float,
): Bitmap {
    val fillHex = when (busType) {
        "blue_electric" -> "#8EECF5"
        "orange_cluster" -> "#FDBA74"
        "green_devi" -> "#B9FBC0"
        else -> "#98F5E1"
    }
    val borderHex = if (isWatched) "#15803D" else "#0F172A"
    return createMapPointerPillBitmap(
        label = "$routeNumber • $etaText",
        fillHex = fillHex,
        borderHex = borderHex,
        strokeDp = if (isWatched) 2.4f else 1.7f,
        densityScale = densityScale,
    )
}

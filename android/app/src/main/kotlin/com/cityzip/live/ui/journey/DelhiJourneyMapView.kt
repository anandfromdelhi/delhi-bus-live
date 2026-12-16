package com.cityzip.live.ui.journey

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.cityzip.live.R
import com.cityzip.live.currentLanguageTag
import com.cityzip.live.location.JourneyEstimateSnapshot
import com.cityzip.live.model.JourneyRouteOptionDto
import com.cityzip.live.ui.corridor.MapAttributionBadge
import com.cityzip.live.ui.corridor.OPENFREEMAP_DARK_STYLE
import com.cityzip.live.ui.corridor.OPENFREEMAP_LIBERTY_STYLE
import com.cityzip.live.ui.corridor.clampLatLngToDelhiNcr
import com.cityzip.live.ui.corridor.configureDelhiNcrMap
import com.cityzip.live.ui.corridor.createMapPointerPillBitmap
import com.cityzip.live.ui.corridor.createMapTextBadgeBitmap
import com.cityzip.live.ui.corridor.rememberManagedMapView
import com.cityzip.live.ui.theme.LocalIsDarkTheme
import org.maplibre.android.camera.CameraPosition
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

private const val J_PASSED_LINE_SRC = "dbl-j-passed-src"
private const val J_PASSED_LINE_LAYER = "dbl-j-passed-layer"
private const val J_REM_LINE_SRC = "dbl-j-rem-src"
private const val J_REM_LINE_LAYER = "dbl-j-rem-layer"
private const val J_PASSED_STOPS_SRC = "dbl-j-pstops-src"
private const val J_PASSED_STOPS_LAYER = "dbl-j-pstops-layer"
private const val J_UPCOMING_STOPS_SRC = "dbl-j-ustops-src"
private const val J_UPCOMING_STOPS_LAYER = "dbl-j-ustops-layer"
private const val J_DEST_SRC = "dbl-j-dest-src"
private const val J_DEST_DOT_LAYER = "dbl-j-dest-dot-layer"
private const val J_DEST_LABEL_LAYER = "dbl-j-dest-label-layer"
private const val J_DEST_IMG_ID = "dbl-j-dest-img"
private const val J_BUS_SRC = "dbl-j-bus-src"
private const val J_BUS_RING_LAYER = "dbl-j-bus-ring-layer"
private const val J_BUS_DOT_LAYER = "dbl-j-bus-dot-layer"
private const val J_BUS_LABEL_LAYER = "dbl-j-bus-label-layer"
private const val J_BUS_IMG_ID = "dbl-j-bus-img"

private const val DELHI_CENTER_LAT = 28.6139
private const val DELHI_CENTER_LON = 77.2090

internal data class JourneySplitPolylines(
    val passed: List<Pair<Double, Double>>,
    val remaining: List<Pair<Double, Double>>,
)

internal fun splitJourneyPolyline(
    route: JourneyRouteOptionDto,
    estimatedDistM: Double,
    currentStopIndex: Int,
): JourneySplitPolylines {
    val rawPoints: List<Triple<Double, Double, Double>> = if (route.polyline.size >= 2) {
        route.polyline
            .filter { !(it.lat == 0.0 && it.lon == 0.0) }
            .map { Triple(it.lat, it.lon, it.distM) }
    } else {
        route.stops
            .filter { !(it.lat == 0.0 && it.lon == 0.0) }
            .map { Triple(it.lat, it.lon, it.distanceFromOriginM) }
    }
    if (rawPoints.isEmpty()) {
        return JourneySplitPolylines(emptyList(), emptyList())
    }

    val splitDist = if (estimatedDistM > 0.0) {
        estimatedDistM
    } else {
        route.stops.getOrNull(currentStopIndex)?.distanceFromOriginM ?: 0.0
    }

    val passed = mutableListOf<Pair<Double, Double>>()
    val remaining = mutableListOf<Pair<Double, Double>>()

    rawPoints.forEach { (lat, lon, dist) ->
        if (dist <= splitDist) {
            passed.add(lat to lon)
        } else {
            remaining.add(lat to lon)
        }
    }

    if (passed.isNotEmpty() && remaining.isNotEmpty()) {
        // Connect passed and remaining cleanly at the split boundary
        remaining.add(0, passed.last())
    } else if (passed.isEmpty()) {
        // Nothing passed yet -> everything is remaining
    }

    return JourneySplitPolylines(passed = passed, remaining = remaining)
}

internal fun interpolateLatLonOnRoute(
    route: JourneyRouteOptionDto,
    targetDistM: Double,
): Pair<Double, Double>? {
    val pts = if (route.polyline.size >= 2) {
        route.polyline.filter { !(it.lat == 0.0 && it.lon == 0.0) }
            .map { Triple(it.lat, it.lon, it.distM) }
    } else {
        route.stops.filter { !(it.lat == 0.0 && it.lon == 0.0) }
            .map { Triple(it.lat, it.lon, it.distanceFromOriginM) }
    }
    if (pts.isEmpty()) return null
    if (targetDistM <= pts.first().third) return pts.first().first to pts.first().second
    if (targetDistM >= pts.last().third) return pts.last().first to pts.last().second
    for (i in 0 until pts.size - 1) {
        val (lat0, lon0, d0) = pts[i]
        val (lat1, lon1, d1) = pts[i + 1]
        if (targetDistM <= d1) {
            val span = (d1 - d0).coerceAtLeast(1e-3)
            val t = ((targetDistM - d0) / span).coerceIn(0.0, 1.0)
            return (lat0 + (lat1 - lat0) * t) to (lon0 + (lon1 - lon0) * t)
        }
    }
    return pts.last().first to pts.last().second
}

internal fun resolveJourneyBusPosition(
    route: JourneyRouteOptionDto,
    estimate: JourneyEstimateSnapshot?,
): Pair<Double, Double>? {
    val snapLat = estimate?.snappedLat
    val snapLon = estimate?.snappedLon
    if (snapLat != null && snapLon != null && !(snapLat == 0.0 && snapLon == 0.0)) {
        return snapLat to snapLon
    }
    val curStop = route.stops.getOrNull(estimate?.currentStopIndex ?: 0)
        ?: route.stops.firstOrNull()
    if (curStop != null && !(curStop.lat == 0.0 && curStop.lon == 0.0)) {
        return curStop.lat to curStop.lon
    }
    val polyPt = route.polyline.firstOrNull { !(it.lat == 0.0 && it.lon == 0.0) }
    return polyPt?.let { it.lat to it.lon }
}

internal fun computeForwardBearingDeg(
    route: JourneyRouteOptionDto,
    estimatedDistM: Double,
    currentStopIndex: Int,
): Double {
    val poly = route.polyline.filter { !(it.lat == 0.0 && it.lon == 0.0) }
    var p0: Pair<Double, Double>? = null
    var p1: Pair<Double, Double>? = null
    if (poly.size >= 2) {
        for (i in 0 until poly.size - 1) {
            if (poly[i + 1].distM >= estimatedDistM) {
                p0 = poly[i].lat to poly[i].lon
                p1 = poly[i + 1].lat to poly[i + 1].lon
                break
            }
        }
        if (p0 == null) {
            p0 = poly[poly.size - 2].lat to poly[poly.size - 2].lon
            p1 = poly[poly.size - 1].lat to poly[poly.size - 1].lon
        }
    } else if (route.stops.size >= 2) {
        val i0 = currentStopIndex.coerceIn(0, route.stops.size - 2)
        p0 = route.stops[i0].lat to route.stops[i0].lon
        p1 = route.stops[i0 + 1].lat to route.stops[i0 + 1].lon
    }
    if (p0 == null || p1 == null) return 0.0
    val lat1 = Math.toRadians(p0.first)
    val lat2 = Math.toRadians(p1.first)
    val dLon = Math.toRadians(p1.second - p0.second)
    val y = kotlin.math.sin(dLon) * kotlin.math.cos(lat2)
    val x = kotlin.math.cos(lat1) * kotlin.math.sin(lat2) -
        kotlin.math.sin(lat1) * kotlin.math.cos(lat2) * kotlin.math.cos(dLon)
    val brng = Math.toDegrees(kotlin.math.atan2(y, x))
    return (brng + 360.0) % 360.0
}

@Composable
fun DelhiJourneyMapView(
    route: JourneyRouteOptionDto,
    estimate: JourneyEstimateSnapshot?,
    modifier: Modifier = Modifier,
    is3dNavigation: Boolean = false,
    recenterButtonBottomPadding: Dp = 14.dp,
) {
    val isDark = LocalIsDarkTheme.current
    val density = LocalDensity.current
    val context = LocalContext.current
    val langTag = context.currentLanguageTag()
    val styleUrl = if (isDark) OPENFREEMAP_DARK_STYLE else OPENFREEMAP_LIBERTY_STYLE

    val bitmapCache = remember { HashMap<String, Bitmap>() }
    val mapView = rememberManagedMapView(
        styleUrl = styleUrl,
        onDisposeExtra = { bitmapCache.clear() },
    )

    val currentIdx = estimate?.currentStopIndex ?: 0
    val estimatedDistM = estimate?.estimatedDistM ?: 0.0

    val animatedDistAnim = remember(route.routeId) { Animatable(estimatedDistM.toFloat()) }
    LaunchedEffect(estimatedDistM, route.routeId) {
        val target = estimatedDistM.toFloat()
        val current = animatedDistAnim.value
        val delta = kotlin.math.abs(target - current)
        if (delta < 0.25f || target < current - 500f || delta > 8000f) {
            animatedDistAnim.snapTo(target)
        } else {
            val durationMs = (delta * 1.4f).toInt().coerceIn(700, 2200)
            animatedDistAnim.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
            )
        }
    }
    val smoothDistM = animatedDistAnim.value.toDouble()

    val targetBearingDeg = remember(route, smoothDistM, currentIdx) {
        computeForwardBearingDeg(route, smoothDistM, currentIdx).toFloat()
    }
    val animatedBearingAnim = remember(route.routeId) { Animatable(targetBearingDeg) }
    LaunchedEffect(targetBearingDeg, route.routeId) {
        val cur = animatedBearingAnim.value
        val diff = ((targetBearingDeg - cur + 540f) % 360f) - 180f
        if (kotlin.math.abs(diff) < 0.5f) {
            animatedBearingAnim.snapTo(targetBearingDeg)
        } else {
            animatedBearingAnim.animateTo(
                targetValue = cur + diff,
                animationSpec = tween(durationMillis = 450, easing = LinearEasing),
            )
        }
    }
    val smoothBearingDeg = ((animatedBearingAnim.value.toDouble() % 360.0) + 360.0) % 360.0

    val splitLines = remember(route, smoothDistM, currentIdx) {
        splitJourneyPolyline(route, smoothDistM, currentIdx)
    }
    val busPos = remember(route, estimate, smoothDistM) {
        if (estimate?.snappedLat != null && estimate.snappedLon != null) {
            interpolateLatLonOnRoute(route, smoothDistM)
                ?: resolveJourneyBusPosition(route, estimate)
        } else {
            resolveJourneyBusPosition(route, estimate)
        }
    }

    val latestRoute by rememberUpdatedState(route)
    val latestCurrentIdx by rememberUpdatedState(currentIdx)
    val latestSplit by rememberUpdatedState(splitLines)
    val latestBusPos by rememberUpdatedState(busPos)
    val latestIsDark by rememberUpdatedState(isDark)

    val latestIs3d by rememberUpdatedState(is3dNavigation)
    val latestSmoothBearing by rememberUpdatedState(smoothBearingDeg)

    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var activeStyleRef by remember { mutableStateOf<Style?>(null) }
    var hasFittedCamera by remember(route.routeId) { mutableStateOf(false) }
    var was3dNavigation by remember { mutableStateOf(is3dNavigation) }

    fun apply3dNavCamera(map: MapLibreMap, animate: Boolean) {
        val pos = latestBusPos ?: return
        val bearing = latestSmoothBearing
        fun move3d() {
            val topPad = (mapView.height * 0.42).coerceAtLeast(180.0)
            val camPos = CameraPosition.Builder()
                .target(clampLatLngToDelhiNcr(pos.first, pos.second))
                .zoom(16.4)
                .tilt(52.0)
                .bearing(bearing)
                .padding(0.0, topPad, 0.0, 0.0)
                .build()
            val update = CameraUpdateFactory.newCameraPosition(camPos)
            if (animate) map.animateCamera(update, 550) else map.moveCamera(update)
        }
        if (mapView.width > 0 && mapView.height > 0) {
            move3d()
        } else {
            mapView.post {
                if (mapView.width > 0 && mapView.height > 0) move3d()
            }
        }
    }

    fun fitJourneyCamera(map: MapLibreMap, animate: Boolean, markFitted: Boolean = true) {
        val points = buildList {
            latestBusPos?.let { add(clampLatLngToDelhiNcr(it.first, it.second)) }
            latestRoute.stops
                .drop(latestCurrentIdx.coerceIn(0, (latestRoute.stops.size - 1).coerceAtLeast(0)))
                .filter { !(it.lat == 0.0 && it.lon == 0.0) }
                .forEach { add(clampLatLngToDelhiNcr(it.lat, it.lon)) }
            if (isEmpty()) {
                latestSplit.remaining.forEach { add(clampLatLngToDelhiNcr(it.first, it.second)) }
                latestSplit.passed.forEach { add(clampLatLngToDelhiNcr(it.first, it.second)) }
            }
        }
        fun applyUpdate() {
            val cur = map.cameraPosition
            if (cur.tilt != 0.0 || cur.bearing != 0.0 || (cur.padding?.any { it != 0.0 } == true)) {
                map.moveCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder(cur)
                            .tilt(0.0)
                            .bearing(0.0)
                            .padding(0.0, 0.0, 0.0, 0.0)
                            .build()
                    )
                )
            }
            val padPx = with(density) { 52.dp.roundToPx() }
            val update = when {
                points.size >= 2 -> {
                    val bounds = LatLngBounds.Builder().includes(points).build()
                    CameraUpdateFactory.newLatLngBounds(bounds, padPx, padPx, padPx, padPx)
                }
                points.size == 1 -> CameraUpdateFactory.newLatLngZoom(points.first(), 14.5)
                else -> CameraUpdateFactory.newLatLngZoom(LatLng(DELHI_CENTER_LAT, DELHI_CENTER_LON), 12.0)
            }
            if (animate) {
                map.animateCamera(update, 480)
            } else {
                map.moveCamera(update)
            }
            if (markFitted) {
                hasFittedCamera = true
            }
        }
        if (mapView.width > 0 && mapView.height > 0) {
            applyUpdate()
        } else {
            mapView.post {
                if (mapView.width > 0 && mapView.height > 0) {
                    applyUpdate()
                }
            }
        }
    }

    fun updateOrCreateLine(
        style: Style,
        sourceId: String,
        layerId: String,
        coords: List<Pair<Double, Double>>,
        colorHex: String,
        width: Float,
        opacity: Float,
    ) {
        val fc = if (coords.size >= 2) {
            val pts = coords.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
            FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(pts)))
        } else {
            FeatureCollection.fromFeatures(emptyList())
        }
        val src = style.getSourceAs<GeoJsonSource>(sourceId)
        if (src != null) {
            src.setGeoJson(fc)
        } else {
            style.addSource(GeoJsonSource(sourceId, fc))
            style.addLayer(
                LineLayer(layerId, sourceId).withProperties(
                    PropertyFactory.lineColor(colorHex),
                    PropertyFactory.lineWidth(width),
                    PropertyFactory.lineOpacity(opacity),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
        }
    }

    fun syncJourneyStyle(style: Style) {
        if (!style.isFullyLoaded) return

        // 1. Passed & remaining route lines
        updateOrCreateLine(
            style = style,
            sourceId = J_PASSED_LINE_SRC,
            layerId = J_PASSED_LINE_LAYER,
            coords = latestSplit.passed,
            colorHex = "#94A3B8",
            width = 4.5f,
            opacity = 0.65f,
        )
        updateOrCreateLine(
            style = style,
            sourceId = J_REM_LINE_SRC,
            layerId = J_REM_LINE_LAYER,
            coords = latestSplit.remaining,
            colorHex = if (latestIsDark) "#90DBF4" else "#3A60A8",
            width = 5.5f,
            opacity = 0.90f,
        )

        // 2. Stop dots (passed vs upcoming, excluding destination)
        val stops = latestRoute.stops
        val passedFeatures = mutableListOf<Feature>()
        val upcomingFeatures = mutableListOf<Feature>()
        stops.forEachIndexed { idx, s ->
            if (s.lat == 0.0 && s.lon == 0.0) return@forEachIndexed
            if (idx == stops.lastIndex) return@forEachIndexed
            val feat = Feature.fromGeometry(Point.fromLngLat(s.lon, s.lat))
            if (idx <= latestCurrentIdx) {
                passedFeatures.add(feat)
            } else {
                upcomingFeatures.add(feat)
            }
        }
        val passedFc = FeatureCollection.fromFeatures(passedFeatures)
        val passedSrc = style.getSourceAs<GeoJsonSource>(J_PASSED_STOPS_SRC)
        if (passedSrc != null) {
            passedSrc.setGeoJson(passedFc)
        } else {
            style.addSource(GeoJsonSource(J_PASSED_STOPS_SRC, passedFc))
            style.addLayer(
                CircleLayer(J_PASSED_STOPS_LAYER, J_PASSED_STOPS_SRC).withProperties(
                    PropertyFactory.circleRadius(4.5f),
                    PropertyFactory.circleColor("#94A3B8"),
                    PropertyFactory.circleStrokeWidth(1.5f),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                )
            )
        }

        val upcomingFc = FeatureCollection.fromFeatures(upcomingFeatures)
        val upcomingSrc = style.getSourceAs<GeoJsonSource>(J_UPCOMING_STOPS_SRC)
        if (upcomingSrc != null) {
            upcomingSrc.setGeoJson(upcomingFc)
        } else {
            style.addSource(GeoJsonSource(J_UPCOMING_STOPS_SRC, upcomingFc))
            style.addLayer(
                CircleLayer(J_UPCOMING_STOPS_LAYER, J_UPCOMING_STOPS_SRC).withProperties(
                    PropertyFactory.circleRadius(5.5f),
                    PropertyFactory.circleColor("#38BDF8"),
                    PropertyFactory.circleStrokeWidth(1.8f),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                )
            )
        }

        // 2b. Interchange stops highlighted distinctly
        val interchangeFeatures = stops.mapIndexedNotNull { idx, s ->
            if (!s.isInterchange || idx == stops.lastIndex || (s.lat == 0.0 && s.lon == 0.0)) return@mapIndexedNotNull null
            val col = s.colorHex.takeIf { it.isNotBlank() } ?: "#F59E0B"
            Feature.fromGeometry(Point.fromLngLat(s.lon, s.lat)).apply {
                addStringProperty("color", col)
            }
        }
        val interchangeFc = FeatureCollection.fromFeatures(interchangeFeatures)
        val exInterSrc = style.getSourceAs<GeoJsonSource>("dbl-j-inter-src")
        if (exInterSrc != null) {
            exInterSrc.setGeoJson(interchangeFc)
        } else {
            style.addSource(GeoJsonSource("dbl-j-inter-src", interchangeFc))
            style.addLayer(
                CircleLayer("dbl-j-inter-ring-layer", "dbl-j-inter-src").withProperties(
                    PropertyFactory.circleRadius(9.0f),
                    PropertyFactory.circleColor("#FFFFFF"),
                    PropertyFactory.circleStrokeColor("#D97706"),
                    PropertyFactory.circleStrokeWidth(2.8f),
                )
            )
            style.addLayer(
                CircleLayer("dbl-j-inter-dot-layer", "dbl-j-inter-src").withProperties(
                    PropertyFactory.circleRadius(4.4f),
                    PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
                )
            )
        }

        // 3. Destination pin + badge
        val destStop = stops.lastOrNull()?.takeIf { !(it.lat == 0.0 && it.lon == 0.0) }
        val destFc = if (destStop != null) {
            FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(destStop.lon, destStop.lat)))
        } else {
            FeatureCollection.fromFeatures(emptyList())
        }
        val curLang = context.currentLanguageTag()
        val destImgId = "${J_DEST_IMG_ID}_$curLang"
        if (style.getImage(destImgId) == null) {
            val bmp = bitmapCache.getOrPut(destImgId) {
                createMapTextBadgeBitmap(
                    label = context.getString(R.string.badge_get_off),
                    fillHex = "#8B3D7E",
                    textHex = "#FFFFFF",
                    borderHex = "#FFFFFF",
                    densityScale = density.density,
                )
            }
            style.addImage(destImgId, bmp)
        }
        val destSrc = style.getSourceAs<GeoJsonSource>(J_DEST_SRC)
        if (destSrc != null) {
            destSrc.setGeoJson(destFc)
            style.getLayerAs<SymbolLayer>(J_DEST_LABEL_LAYER)?.setProperties(
                PropertyFactory.iconImage(destImgId),
            )
        } else {
            style.addSource(GeoJsonSource(J_DEST_SRC, destFc))
            style.addLayer(
                CircleLayer(J_DEST_DOT_LAYER, J_DEST_SRC).withProperties(
                    PropertyFactory.circleRadius(8.5f),
                    PropertyFactory.circleColor("#8B3D7E"),
                    PropertyFactory.circleStrokeWidth(2.2f),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                )
            )
            style.addLayer(
                SymbolLayer(J_DEST_LABEL_LAYER, J_DEST_SRC).withProperties(
                    PropertyFactory.iconImage(destImgId),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    PropertyFactory.iconOffset(arrayOf(0f, -13f)),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                )
            )
        }

        // 4. Live Bus Marker
        val pos = latestBusPos
        val busFc = if (pos != null) {
            FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(pos.second, pos.first)))
        } else {
            FeatureCollection.fromFeatures(emptyList())
        }
        val busImgKey = "${J_BUS_IMG_ID}_${latestRoute.routeNumber}_$curLang"
        if (style.getImage(busImgKey) == null) {
            val bmp = bitmapCache.getOrPut(busImgKey) {
                createMapPointerPillBitmap(
                    label = context.getString(R.string.chip_bus_route, latestRoute.routeNumber),
                    fillHex = "#B9FBC0",
                    borderHex = "#15803D",
                    strokeDp = 2.2f,
                    densityScale = density.density,
                )
            }
            style.addImage(busImgKey, bmp)
        }
        val busSrc = style.getSourceAs<GeoJsonSource>(J_BUS_SRC)
        if (busSrc != null) {
            busSrc.setGeoJson(busFc)
            style.getLayerAs<SymbolLayer>(J_BUS_LABEL_LAYER)?.setProperties(
                PropertyFactory.iconImage(busImgKey),
            )
        } else {
            style.addSource(GeoJsonSource(J_BUS_SRC, busFc))
            style.addLayer(
                CircleLayer(J_BUS_RING_LAYER, J_BUS_SRC).withProperties(
                    PropertyFactory.circleRadius(10.5f),
                    PropertyFactory.circleColor("#FFFFFF"),
                )
            )
            style.addLayer(
                CircleLayer(J_BUS_DOT_LAYER, J_BUS_SRC).withProperties(
                    PropertyFactory.circleRadius(7.5f),
                    PropertyFactory.circleColor("#15803D"),
                )
            )
            style.addLayer(
                SymbolLayer(J_BUS_LABEL_LAYER, J_BUS_SRC).withProperties(
                    PropertyFactory.iconImage(busImgKey),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    PropertyFactory.iconOffset(arrayOf(0f, -13f)),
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
            syncJourneyStyle(loadedStyle)
            if (latestIs3d) {
                apply3dNavCamera(map, animate = false)
            } else {
                fitJourneyCamera(map, animate = false)
            }
        }
    }

    LaunchedEffect(is3dNavigation, mapLibreRef) {
        val map = mapLibreRef ?: return@LaunchedEffect
        map.uiSettings.isRotateGesturesEnabled = is3dNavigation
        map.uiSettings.isTiltGesturesEnabled = is3dNavigation
        if (is3dNavigation && !was3dNavigation) {
            apply3dNavCamera(map, animate = true)
        } else if (!is3dNavigation && was3dNavigation) {
            fitJourneyCamera(map, animate = true)
        }
        was3dNavigation = is3dNavigation
    }

    LaunchedEffect(is3dNavigation, mapLibreRef) {
        if (!is3dNavigation) return@LaunchedEffect
        val map = mapLibreRef ?: return@LaunchedEffect
        snapshotFlow { latestBusPos to latestSmoothBearing }
            .collect { (pos, _) ->
                if (pos != null && latestIs3d) {
                    apply3dNavCamera(map, animate = false)
                }
            }
    }

    LaunchedEffect(splitLines, busPos, currentIdx, activeStyleRef, langTag) {
        val style = activeStyleRef ?: return@LaunchedEffect
        syncJourneyStyle(style)
        val map = mapLibreRef
        if (map != null && !hasFittedCamera) {
            if (is3dNavigation) {
                apply3dNavCamera(map, animate = false)
            } else {
                fitJourneyCamera(map, animate = false)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        configureDelhiNcrMap(map)
                        map.uiSettings.isRotateGesturesEnabled = latestIs3d
                        map.uiSettings.isTiltGesturesEnabled = latestIs3d
                        map.uiSettings.isAttributionEnabled = false
                        map.uiSettings.isLogoEnabled = false
                        if (latestIs3d) {
                            apply3dNavCamera(map, animate = false)
                        } else {
                            fitJourneyCamera(map, animate = false, markFitted = false)
                        }
                        mapLibreRef = map
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        MapAttributionBadge(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = 10.dp),
        )

        FloatingActionButton(
            onClick = {
                mapLibreRef?.let { map ->
                    if (is3dNavigation) {
                        apply3dNavCamera(map, animate = true)
                    } else {
                        fitJourneyCamera(map, animate = true)
                    }
                }
            },
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 3.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = recenterButtonBottomPadding)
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

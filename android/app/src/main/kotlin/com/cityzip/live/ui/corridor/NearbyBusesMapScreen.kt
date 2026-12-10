package com.cityzip.live.ui.corridor

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import com.cityzip.live.R
import com.cityzip.live.location.LocationHelper
import com.cityzip.live.model.ApproachingBusDto
import com.cityzip.live.model.NearbyBusDto
import com.cityzip.live.ui.theme.DeepGreenAccent
import com.cityzip.live.ui.theme.LocalIsDarkTheme
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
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

private const val NB_METRO_LINE_SRC = "nb-metro-lines-src"
private const val NB_METRO_LINE_LAYER = "nb-metro-lines-layer"
private const val NB_METRO_ST_SRC = "nb-metro-st-src"
private const val NB_METRO_ST_LAYER = "nb-metro-st-layer"
private const val NB_ROUTE_SRC = "nb-selected-route-src"
private const val NB_ROUTE_LAYER = "nb-selected-route-layer"
private const val NB_CENTER_SRC = "nb-center-src"
private const val NB_CENTER_RING_LAYER = "nb-center-ring-layer"
private const val NB_CENTER_DOT_LAYER = "nb-center-dot-layer"
private const val NB_BUS_SRC = "nb-buses-src"
private const val NB_BUS_LAYER = "nb-buses-layer"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbyBusesMapScreen(
    state: CorridorUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRequestGps: () -> Unit,
    onSelectRadius: (Int) -> Unit,
    onSelectFilter: (String) -> Unit,
    onToggleMetroOverlay: () -> Unit,
    onBusClicked: (NearbyBusDto) -> Unit,
    onDismissBusDetails: () -> Unit,
) {
    val isDark = LocalIsDarkTheme.current
    val density = LocalDensity.current
    val context = LocalContext.current
    val gpsCenterLabel = stringResource(R.string.nearby_center_gps)

    var pendingSystemGpsCheck by remember { mutableStateOf(false) }
    var showEnableGpsDialog by remember { mutableStateOf(false) }

    val gpsResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK || LocationHelper.isSystemLocationEnabled(context)) {
            onRequestGps()
        }
    }

    val locationSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        if (LocationHelper.isSystemLocationEnabled(context)) {
            onRequestGps()
        }
    }

    fun promptEnableSystemGps() {
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2_500L).build()
        val settingsRequest = LocationSettingsRequest.Builder()
            .addLocationRequest(locationRequest)
            .setAlwaysShow(true)
            .build()
        LocationServices.getSettingsClient(context)
            .checkLocationSettings(settingsRequest)
            .addOnSuccessListener {
                onRequestGps()
            }
            .addOnFailureListener { exc ->
                if (exc is ResolvableApiException) {
                    runCatching {
                        gpsResolutionLauncher.launch(
                            IntentSenderRequest.Builder(exc.resolution).build()
                        )
                    }.onFailure {
                        showEnableGpsDialog = true
                    }
                } else {
                    showEnableGpsDialog = true
                }
            }
    }

    fun handleGpsAction(forceFetchGps: Boolean, recenterOnMap: () -> Unit) {
        if (!LocationHelper.hasLocationPermission(context)) {
            pendingSystemGpsCheck = true
            onRequestGps()
            return
        }
        if (!LocationHelper.isSystemLocationEnabled(context)) {
            promptEnableSystemGps()
            return
        }
        if (forceFetchGps || state.gpsFix == null || state.nearbyCenterLabel != gpsCenterLabel) {
            onRequestGps()
        }
        recenterOnMap()
    }

    LaunchedEffect(state.hasLocationPermission) {
        if (pendingSystemGpsCheck && state.hasLocationPermission) {
            pendingSystemGpsCheck = false
            if (!LocationHelper.isSystemLocationEnabled(context)) {
                promptEnableSystemGps()
            }
        }
    }

    val filteredBuses = remember(state.nearbyBuses, state.nearbyBusesFilter) {
        when (state.nearbyBusesFilter) {
            "AC" -> state.nearbyBuses.filter { it.isAc }
            "ELECTRIC" -> state.nearbyBuses.filter { it.isElectric }
            else -> state.nearbyBuses
        }
    }

    val centerLat = state.nearbyCenterLat ?: state.gpsFix?.lat ?: 28.6329
    val centerLon = state.nearbyCenterLon ?: state.gpsFix?.lon ?: 77.2196

    val latestBuses by rememberUpdatedState(filteredBuses)
    val latestCenter by rememberUpdatedState(centerLat to centerLon)
    val latestDetails by rememberUpdatedState(state.selectedNearbyBusDetails)
    val latestMetro by rememberUpdatedState(state.metroNetwork)
    val latestShowMetro by rememberUpdatedState(state.showMetroOverlayOnMap)
    val latestOnBusClick by rememberUpdatedState(onBusClicked)
    val latestIsDark by rememberUpdatedState(isDark)

    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var activeStyleRef by remember { mutableStateOf<Style?>(null) }
    var hasFittedInitial by remember { mutableStateOf(false) }
    var lastFittedRadiusM by remember { mutableIntStateOf(state.nearbyBusesRadiusM) }
    var lastFittedCenter by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    val styleUrl = if (isDark) OPENFREEMAP_DARK_STYLE else OPENFREEMAP_LIBERTY_STYLE
    val bitmapCache = remember { HashMap<String, Bitmap>() }
    val mapView = rememberManagedMapView(styleUrl = styleUrl, onDisposeExtra = { bitmapCache.clear() })

    fun fitCamera(map: MapLibreMap, animate: Boolean) {
        val (cLat, cLon) = latestCenter
        val pts = buildList {
            add(clampLatLngToDelhiNcr(cLat, cLon))
            latestBuses.take(25).forEach { add(clampLatLngToDelhiNcr(it.lat, it.lon)) }
        }
        val padPx = with(density) { 52.dp.roundToPx() }
        val update = if (pts.size >= 2) {
            val bounds = LatLngBounds.Builder().includes(pts).build()
            CameraUpdateFactory.newLatLngBounds(bounds, padPx, padPx, padPx, padPx)
        } else {
            CameraUpdateFactory.newLatLngZoom(LatLng(cLat, cLon), 14.5)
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
        val exMLineSrc = style.getSourceAs<GeoJsonSource>(NB_METRO_LINE_SRC)
        if (exMLineSrc != null) exMLineSrc.setGeoJson(mLineFc) else {
            style.addSource(GeoJsonSource(NB_METRO_LINE_SRC, mLineFc))
            style.addLayer(
                LineLayer(NB_METRO_LINE_LAYER, NB_METRO_LINE_SRC).withProperties(
                    PropertyFactory.lineColor(Expression.get("color")),
                    PropertyFactory.lineWidth(2.4f),
                    PropertyFactory.lineOpacity(0.55f),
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
        val exMStSrc = style.getSourceAs<GeoJsonSource>(NB_METRO_ST_SRC)
        if (exMStSrc != null) exMStSrc.setGeoJson(mStFc) else {
            style.addSource(GeoJsonSource(NB_METRO_ST_SRC, mStFc))
            style.addLayer(
                CircleLayer(NB_METRO_ST_LAYER, NB_METRO_ST_SRC).apply {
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

        // 1. Selected bus route polyline
        val selPoly = latestDetails?.polyline.orEmpty()
        val polyPts = selPoly.mapNotNull { p -> if (p.size >= 2) Point.fromLngLat(p[1], p[0]) else null }
        val routeFc = if (polyPts.size >= 2) {
            FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(polyPts)))
        } else {
            FeatureCollection.fromFeatures(emptyList())
        }
        val exRouteSrc = style.getSourceAs<GeoJsonSource>(NB_ROUTE_SRC)
        if (exRouteSrc != null) exRouteSrc.setGeoJson(routeFc) else {
            style.addSource(GeoJsonSource(NB_ROUTE_SRC, routeFc))
            style.addLayer(
                LineLayer(NB_ROUTE_LAYER, NB_ROUTE_SRC).withProperties(
                    PropertyFactory.lineColor(if (latestIsDark) "#FACC15" else "#2563EB"),
                    PropertyFactory.lineWidth(4.8f),
                    PropertyFactory.lineOpacity(0.85f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                )
            )
        }

        // 2. Center pin
        val (cLat, cLon) = latestCenter
        val centerFc = FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(cLon, cLat)))
        val exCSrc = style.getSourceAs<GeoJsonSource>(NB_CENTER_SRC)
        if (exCSrc != null) exCSrc.setGeoJson(centerFc) else {
            style.addSource(GeoJsonSource(NB_CENTER_SRC, centerFc))
            style.addLayer(
                CircleLayer(NB_CENTER_RING_LAYER, NB_CENTER_SRC).withProperties(
                    PropertyFactory.circleRadius(10f),
                    PropertyFactory.circleColor("#FFFFFF"),
                )
            )
            style.addLayer(
                CircleLayer(NB_CENTER_DOT_LAYER, NB_CENTER_SRC).withProperties(
                    PropertyFactory.circleRadius(7f),
                    PropertyFactory.circleColor("#15803D"),
                )
            )
        }

        // 3. Nearby buses
        val seen = mutableListOf<Pair<Double, Double>>()
        val busFeatures = latestBuses.map { bus ->
            val overlap = seen.count { (pLat, pLon) ->
                kotlin.math.abs(pLat - bus.lat) < 0.00018 && kotlin.math.abs(pLon - bus.lon) < 0.00018
            }
            seen.add(bus.lat to bus.lon)
            val (dLat, dLon) = if (overlap == 0) {
                bus.lat to bus.lon
            } else {
                val angle = overlap * (Math.PI / 3.0)
                val r = 0.00022
                (bus.lat + sin(angle) * r) to (bus.lon + cos(angle) * r)
            }
            val selected = bus.vehicleId == state.selectedNearbyBus?.vehicleId
            val iconId = "nb_${bus.busType}_${bus.routeNumber}_${if (selected) "s" else "n"}"
            if (style.getImage(iconId) == null) {
                val bmp = bitmapCache.getOrPut(iconId) {
                    val fillHex = when (bus.busType) {
                        "blue_electric" -> "#8EECF5"
                        "orange_cluster" -> "#FDBA74"
                        "green_devi" -> "#B9FBC0"
                        else -> "#98F5E1"
                    }
                    createMapPointerPillBitmap(
                        label = bus.routeNumber,
                        fillHex = fillHex,
                        borderHex = if (selected) "#FACC15" else "#0F172A",
                        strokeDp = if (selected) 2.8f else 1.7f,
                        densityScale = density.density,
                    )
                }
                style.addImage(iconId, bmp)
            }
            Feature.fromGeometry(Point.fromLngLat(dLon, dLat)).apply {
                addStringProperty("vehicle_id", bus.vehicleId)
                addStringProperty("icon_id", iconId)
            }
        }
        val busFc = FeatureCollection.fromFeatures(busFeatures)
        val exBusSrc = style.getSourceAs<GeoJsonSource>(NB_BUS_SRC)
        if (exBusSrc != null) exBusSrc.setGeoJson(busFc) else {
            style.addSource(GeoJsonSource(NB_BUS_SRC, busFc))
            style.addLayer(
                SymbolLayer(NB_BUS_LAYER, NB_BUS_SRC).withProperties(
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
        filteredBuses,
        centerLat,
        centerLon,
        state.nearbyBusesRadiusM,
        state.isLoadingNearbyBuses,
        state.selectedNearbyBus,
        state.selectedNearbyBusDetails,
        state.metroNetwork,
        state.showMetroOverlayOnMap,
        activeStyleRef,
    ) {
        val style = activeStyleRef ?: return@LaunchedEffect
        syncStyle(style)
        val map = mapLibreRef
        if (map != null) {
            val centerChanged = lastFittedCenter?.let { (prevLat, prevLon) ->
                kotlin.math.abs(prevLat - centerLat) > 0.0005 ||
                    kotlin.math.abs(prevLon - centerLon) > 0.0005
            } ?: false
            if (!hasFittedInitial && filteredBuses.isNotEmpty()) {
                fitCamera(map, animate = false)
                hasFittedInitial = true
                lastFittedRadiusM = state.nearbyBusesRadiusM
                lastFittedCenter = centerLat to centerLon
            } else if (centerChanged || (state.nearbyBusesRadiusM != lastFittedRadiusM && !state.isLoadingNearbyBuses)) {
                fitCamera(map, animate = true)
                lastFittedRadiusM = state.nearbyBusesRadiusM
                lastFittedCenter = centerLat to centerLon
            }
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
                                text = stringResource(R.string.nearby_map_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                            )
                            Text(
                                text = state.nearbyCenterLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                handleGpsAction(forceFetchGps = true) {
                                    mapLibreRef?.let { fitCamera(it, animate = true) }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MyLocation,
                                contentDescription = stringResource(R.string.nearby_enable_gps),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(onClick = onRefresh) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.cd_refresh),
                            )
                        }
                    }
                }

                // Radius + Bus Type filter row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(500 to "500 m", 1000 to "1 km", 2000 to "2 km", 5000 to "5 km").forEach { (rM, label) ->
                        FilterChip(
                            selected = state.nearbyBusesRadiusM == rM,
                            onClick = { onSelectRadius(rM) },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    listOf(
                        "ALL" to stringResource(R.string.nearby_filter_all),
                        "AC" to stringResource(R.string.nearby_filter_ac),
                        "ELECTRIC" to stringResource(R.string.nearby_filter_electric),
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = state.nearbyBusesFilter == key,
                            onClick = { onSelectFilter(key) },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }

                if (state.isLoadingNearbyBuses) {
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
                            }

                            map.addOnMapClickListener { latLng ->
                                val screenPt = map.projection.toScreenLocation(latLng)
                                val hits = map.queryRenderedFeatures(screenPt, NB_BUS_LAYER)
                                val vid = hits.firstOrNull()?.getStringProperty("vehicle_id")
                                if (vid != null) {
                                    val tapped = latestBuses.firstOrNull { it.vehicleId == vid }
                                    if (tapped != null) {
                                        latestOnBusClick(tapped)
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

            // Live count badge (TopStart)
            val radiusLabel = if (state.nearbyBusesRadiusM >= 1000) {
                "${state.nearbyBusesRadiusM / 1000} km"
            } else {
                "${state.nearbyBusesRadiusM} m"
            }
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
                        text = stringResource(R.string.nearby_buses_count, filteredBuses.size, radiusLabel),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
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

            // Re-center / Use GPS FAB
            FloatingActionButton(
                onClick = {
                    handleGpsAction(forceFetchGps = false) {
                        mapLibreRef?.let { fitCamera(it, animate = true) }
                    }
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
    }

    state.selectedNearbyBus?.let { nb ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val asApproaching = ApproachingBusDto(
            vehicleId = nb.vehicleId,
            routeId = nb.routeId,
            routeNumber = nb.routeNumber,
            agencyId = nb.agencyId,
            busType = nb.busType,
            busTypeLabel = nb.busTypeLabel,
            isAc = nb.isAc,
            fuelType = nb.fuelType,
            headsign = nb.headsign,
            lastStopName = nb.lastStopName,
            destinationStopName = nb.lastStopName,
            distanceKm = nb.distanceM / 1000.0,
            etaMinutes = 0,
            nearStop = nb.nearStop,
            lastPingSec = nb.lastPingSec,
            isElectric = nb.isElectric,
            avgSpeedMps = nb.avgSpeedMps,
            lat = nb.lat,
            lon = nb.lon,
        )
        ModalBottomSheet(
            onDismissRequest = onDismissBusDetails,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            BusDetailsSheetContent(
                bus = asApproaching,
                details = state.selectedNearbyBusDetails,
                originName = nb.firstStopName,
                destName = nb.lastStopName,
                isLoading = state.isLoadingBusDetails,
                error = state.busDetailsError,
                watchedAlarm = null,
                useExpectedBusLocation = state.useExpectedBusLocation,
                onToggleAlarm = {},
                showAlarmButton = false,
            )
        }
    }

    if (showEnableGpsDialog) {
        AlertDialog(
            onDismissRequest = { showEnableGpsDialog = false },
            title = { Text(stringResource(R.string.dialog_enable_gps_title)) },
            text = { Text(stringResource(R.string.dialog_enable_gps_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showEnableGpsDialog = false
                        runCatching {
                            locationSettingsLauncher.launch(
                                Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                            )
                        }
                    }
                ) {
                    Text(stringResource(R.string.btn_open_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEnableGpsDialog = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
        )
    }
}

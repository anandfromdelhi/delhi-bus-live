package com.cityzip.live.ui.metro

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.cityzip.live.R
import com.cityzip.live.location.JourneyEstimateSnapshot
import com.cityzip.live.model.JourneyRouteOptionDto
import com.cityzip.live.model.MetroJourneyLegDto
import com.cityzip.live.model.MetroJourneyResponse
import com.cityzip.live.model.MetroJourneyRouteOptionDto
import com.cityzip.live.model.MetroJourneyViewMode
import com.cityzip.live.model.MetroSchematicResponse
import com.cityzip.live.model.MetroStationDetailsResponse
import com.cityzip.live.model.TransitMode
import com.cityzip.live.notifications.ActiveJourneySession
import com.cityzip.live.ui.corridor.MapAttributionBadge
import com.cityzip.live.ui.corridor.MetroSuggestionCard
import com.cityzip.live.ui.corridor.OPENFREEMAP_DARK_STYLE
import com.cityzip.live.ui.corridor.OPENFREEMAP_LIBERTY_STYLE
import com.cityzip.live.ui.corridor.clampLatLngToDelhiNcr
import com.cityzip.live.ui.corridor.configureDelhiNcrMap
import com.cityzip.live.ui.corridor.createMapPointerPillBitmap
import com.cityzip.live.ui.corridor.rememberManagedMapView
import com.cityzip.live.ui.journey.ArrivalConfirmBanner
import com.cityzip.live.ui.journey.FloatingBubbleToggleChip
import com.cityzip.live.ui.journey.computeForwardBearingDeg
import com.cityzip.live.ui.journey.resolveJourneyBusPosition
import com.cityzip.live.ui.journey.splitJourneyPolyline
import com.cityzip.live.ui.theme.Celadon
import com.cityzip.live.ui.theme.DeepGreenAccent
import com.cityzip.live.ui.theme.DeepInk
import com.cityzip.live.ui.theme.LocalIsDarkTheme
import kotlin.math.ceil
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetroJourneyResultScreen(
    response: MetroJourneyResponse,
    schematic: MetroSchematicResponse?,
    selectedRouteIndex: Int,
    viewMode: MetroJourneyViewMode,
    activeSession: ActiveJourneySession? = null,
    defaultDelhiMap3dNav: Boolean = true,
    micListenerEnabled: Boolean = true,
    onSelectRouteOption: (Int) -> Unit,
    onSelectViewMode: (MetroJourneyViewMode) -> Unit,
    onStationTap: (String) -> Unit,
    onStartNavigation: (MetroJourneyRouteOptionDto) -> Unit = {},
    onEndNavigation: () -> Unit = {},
    onToggleMicListener: (Boolean) -> Unit = {},
    onToggleFloatingBubblePref: (Boolean) -> Unit = {},
    onConfirmArrival: () -> Unit = {},
    onDismissArrivalPrompt: () -> Unit = {},
    onBack: () -> Unit,
) {
    val routes = response.routes
    val activeRoute = routes.getOrElse(selectedRouteIndex) { routes.firstOrNull() }
    val metroSession = activeSession?.takeIf { it.transitMode == TransitMode.METRO }
    val isLiveNav = metroSession != null &&
        metroSession.metroFromStation?.stopId == response.fromStation.stopId &&
        metroSession.metroToStation?.stopId == response.toStation.stopId &&
        (activeRoute == null || metroSession.metroRoute?.routeId == activeRoute.routeId)
    var is3dNavigation by remember(defaultDelhiMap3dNav) { mutableStateOf(defaultDelhiMap3dNav) }
    var showConnectorsSheet by remember { mutableStateOf(false) }
    var wasLiveNav by remember { mutableStateOf(isLiveNav) }
    LaunchedEffect(isLiveNav) {
        if (isLiveNav && !wasLiveNav && defaultDelhiMap3dNav) {
            is3dNavigation = true
        }
        wasLiveNav = isLiveNav
    }

    val passedStationIds = remember(metroSession?.estimate?.currentStopIndex, metroSession?.route) {
        val sess = metroSession ?: return@remember emptySet()
        sess.route.stops
            .take(sess.estimate.currentStopIndex.coerceIn(0, sess.route.stops.size))
            .map { it.stopId.removePrefix("metro:") }
            .toSet()
    }
    val currentStationId = remember(metroSession?.estimate?.currentStopIndex, metroSession?.route) {
        val sess = metroSession ?: return@remember null
        sess.route.stops.getOrNull(sess.estimate.currentStopIndex)?.stopId?.removePrefix("metro:")
    }
    val liveSchematicPos = remember(metroSession?.estimate?.estimatedDistM, metroSession?.estimate?.currentStopIndex, metroSession?.route) {
        val sess = metroSession ?: return@remember null
        interpolateMetroSchematicPosition(
            unifiedStops = sess.route.stops,
            estimatedDistM = sess.estimate.estimatedDistM,
            currentStopIndex = sess.estimate.currentStopIndex,
        )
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
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${response.fromStation.name} → ${response.toStation.name}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (activeRoute != null) {
                            val changesText = if (activeRoute.interchangesCount == 0) {
                                stringResource(R.string.metro_changes_none)
                            } else {
                                stringResource(R.string.metro_changes_fmt, activeRoute.interchangesCount)
                            }
                            Text(
                                text = "${activeRoute.totalMinutes} min • ${stringResource(R.string.metro_stops_fmt, activeRoute.stopsCount)} • $changesText",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (isLiveNav) {
                        OutlinedButton(
                            onClick = onEndNavigation,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.metro_end_navigation),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                // Landmark walk / entry & exit gate context + >1km Bus/Feeder connector notice
                val hasLocationWalk = response.originWalkM > 0 || response.destWalkM > 0
                if (hasLocationWalk) {
                    val walkParts = buildList {
                        if (response.originWalkM > 0) {
                            val gateTxt = response.originEntryGate?.let { " (${it.gateName})" }.orEmpty()
                            add("Board: ${response.fromStation.name}$gateTxt • ${if (response.originWalkM >= 1000) String.format("%.1f km", response.originWalkM / 1000.0) else "${response.originWalkM}m"}")
                        }
                        if (response.destWalkM > 0) {
                            val gateTxt = response.destExitGate?.let { " (${it.gateName})" }.orEmpty()
                            add("Exit: ${response.toStation.name}$gateTxt • ${if (response.destWalkM >= 1000) String.format("%.1f km", response.destWalkM / 1000.0) else "${response.destWalkM}m"}")
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = walkParts.joinToString("  •  "),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
                if (!response.fallbackNotice.isNullOrBlank()) {
                    Surface(
                        onClick = { if (response.connectorSuggestions.isNotEmpty()) showConnectorsSheet = true },
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = response.fallbackNotice,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (response.connectorSuggestions.isNotEmpty()) {
                                Text(
                                    text = "Options",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                    }
                }

                // Live Metro Navigation Status Banner
                if (metroSession != null && isLiveNav) {
                    val est = metroSession.estimate
                    val nextStopName = metroSession.route.stops.getOrNull(est.nextStopIndex)?.name
                        ?: response.toStation.name
                    val minsLeft = ceil(est.etaToDestSec / 60.0)
                        .toInt()
                        .coerceAtLeast(if (est.stopsLeftToDestination == 0) 0 else 1)
                    Surface(
                        color = Celadon.copy(alpha = 0.42f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.metro_next_station_fmt,
                                        nextStopName,
                                        est.stopsLeftToDestination,
                                        minsLeft,
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = DeepInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(6.dp))
                                FloatingBubbleToggleChip(
                                    onPreferenceChanged = onToggleFloatingBubblePref,
                                )
                                Spacer(Modifier.width(6.dp))
                                Surface(
                                    onClick = { onToggleMicListener(!micListenerEnabled) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (micListenerEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (micListenerEnabled) Icons.Filled.Mic else Icons.Filled.MicOff,
                                            contentDescription = null,
                                            tint = if (micListenerEnabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = stringResource(
                                                if (micListenerEnabled) R.string.metro_mic_listening_on
                                                else R.string.metro_mic_listening_off
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (micListenerEnabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            if (est.activeDoorSide != null || est.isDelayed || response.activeDelays.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    est.activeDoorSide?.let { side ->
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    if (side.equals("RIGHT", ignoreCase = true)) R.string.metro_doors_right
                                                    else R.string.metro_doors_left
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    if (est.isDelayed || response.activeDelays.isNotEmpty()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.WarningAmber,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(13.dp),
                                            )
                                            Text(
                                                text = stringResource(R.string.metro_delay_detected),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (isLiveNav && metroSession.arrivalPromptPending) {
                    ArrivalConfirmBanner(
                        destinationName = metroSession.destinationName,
                        onConfirmArrival = onConfirmArrival,
                        onKeepTracking = onDismissArrivalPrompt,
                    )
                }

                // Alternative Route Options Selector (when not actively navigating this route)
                if (!isLiveNav && routes.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(routes) { idx, opt ->
                            val selected = idx == selectedRouteIndex
                            Surface(
                                onClick = { onSelectRouteOption(idx) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = opt.tag,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    val ch = if (opt.interchangesCount == 0) {
                                        "Direct"
                                    } else {
                                        "${opt.interchangesCount} chg"
                                    }
                                    Text(
                                        text = "${opt.totalMinutes}m • $ch • ₹${formatInr(opt.fare.standardTokenInr)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                // 3-Mode View Switcher: Track | Metro Map | Delhi Map
                val modeLabels = listOf(
                    MetroJourneyViewMode.TRACK to stringResource(R.string.metro_view_track),
                    MetroJourneyViewMode.SIMPLIFIED_MAP to stringResource(R.string.metro_view_simplified_map),
                    MetroJourneyViewMode.DELHI_MAP to stringResource(R.string.metro_view_delhi_map),
                )
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    modeLabels.forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            selected = viewMode == mode,
                            onClick = { onSelectViewMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = modeLabels.size),
                            icon = {
                                val icon = when (mode) {
                                    MetroJourneyViewMode.TRACK -> Icons.Filled.Timeline
                                    MetroJourneyViewMode.SIMPLIFIED_MAP -> Icons.Filled.Route
                                    MetroJourneyViewMode.DELHI_MAP -> Icons.Filled.Map
                                }
                                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            },
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (!isLiveNav && activeRoute != null) {
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 8.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = { onStartNavigation(activeRoute) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DeepGreenAccent,
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .height(48.dp),
                    ) {
                        Icon(Icons.Filled.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.metro_start_navigation),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        if (activeRoute == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text("No Metro route found.")
            }
            return@Scaffold
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (viewMode) {
                MetroJourneyViewMode.TRACK -> {
                    MetroVerticalTrackView(
                        route = activeRoute,
                        fromStation = response.fromStation,
                        toStation = response.toStation,
                        currentStationId = if (isLiveNav) currentStationId else null,
                        passedStationIds = if (isLiveNav) passedStationIds else emptySet(),
                        onStationTap = onStationTap,
                    )
                }
                MetroJourneyViewMode.SIMPLIFIED_MAP -> {
                    if (schematic != null) {
                        MetroSchematicCanvas(
                            schematic = schematic,
                            highlightedRoute = activeRoute,
                            liveTrainSchematicPos = if (isLiveNav) liveSchematicPos else null,
                            passedStationIds = if (isLiveNav) passedStationIds else emptySet(),
                            onStationTap = onStationTap,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Simplified schematic map unavailable.")
                        }
                    }
                }
                MetroJourneyViewMode.DELHI_MAP -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        MetroDelhiMapOverlayView(
                            route = activeRoute,
                            fromStation = response.fromStation,
                            toStation = response.toStation,
                            unifiedRoute = if (isLiveNav) metroSession.route else null,
                            estimate = if (isLiveNav) metroSession.estimate else null,
                            is3dNavigation = is3dNavigation,
                            modifier = Modifier.fillMaxSize(),
                        )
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
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 16.dp, bottom = 42.dp),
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
                }
            }
        }
    }

    if (showConnectorsSheet && response.connectorSuggestions.isNotEmpty()) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showConnectorsSheet = false },
            sheetState = sheetState,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        text = "Bus & Feeder + Metro Options",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                items(response.connectorSuggestions) { sugg ->
                    MetroSuggestionCard(suggestion = sugg)
                }
            }
        }
    }
}

private fun formatInr(value: Double): String {
    return if (value % 1.0 == 0.0) value.toInt().toString() else String.format("%.1f", value)
}

@Composable
private fun MetroVerticalTrackView(
    route: MetroJourneyRouteOptionDto,
    fromStation: MetroStationDetailsResponse,
    toStation: MetroStationDetailsResponse,
    currentStationId: String? = null,
    passedStationIds: Set<String> = emptySet(),
    onStationTap: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Fare & Trip Summary Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        FareMetricBadge(
                            label = stringResource(R.string.metro_fare_token),
                            value = "₹${formatInr(route.fare.standardTokenInr)}",
                            highlight = true,
                        )
                        FareMetricBadge(
                            label = stringResource(R.string.metro_fare_card),
                            value = "₹${formatInr(route.fare.smartCardInr)}",
                            highlight = false,
                        )
                        FareMetricBadge(
                            label = stringResource(R.string.metro_fare_sunday),
                            value = "₹${formatInr(route.fare.sundayHolidayInr)}",
                            highlight = false,
                        )
                    }
                    if (route.fare.breakdown.isNotBlank()) {
                        Text(
                            text = "${route.fare.breakdown} • ${route.distanceKm} km",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (route.fare.offPeakNote.isNotBlank()) {
                        Text(
                            text = route.fare.offPeakNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Entry Station Gates Summary (if available)
        if (fromStation.gates.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.metro_entry_gates_header, fromStation.name),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            text = fromStation.gates.take(4).joinToString(" • ") {
                                if (it.landmark.isNotBlank()) "${it.gateName} (${it.landmark})" else it.gateName
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Vertical "Where's My Train" Style Track per Leg
        route.legs.forEachIndexed { legIndex, leg ->
            if (leg.kind == "WALK") {
                item(key = "walk_$legIndex") {
                    WalkTransferCard(leg = leg)
                }
            } else {
                // If previous leg was METRO (same-station interchange), show interchange transfer banner
                if (legIndex > 0 && route.legs[legIndex - 1].kind == "METRO") {
                    item(key = "interchange_$legIndex") {
                        InterchangeTransferCard(
                            stationName = leg.fromStationName,
                            toLineName = leg.lineName,
                            toLineColor = parseMetroColor(leg.colorHex),
                        )
                    }
                }

                item(key = "leg_${legIndex}_${leg.lineKey}") {
                    MetroLegTrackCard(
                        leg = leg,
                        isFirstLeg = legIndex == 0,
                        isLastLeg = legIndex == route.legs.lastIndex,
                        currentStationId = currentStationId,
                        passedStationIds = passedStationIds,
                        onStationTap = onStationTap,
                    )
                }
            }
        }

        // Last Stop Exit Gates & Areas Card (Requirement #16)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DoorFront,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.metro_dest_exits_header, toStation.name),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    if (toStation.gates.isEmpty()) {
                        Text(
                            text = stringResource(R.string.metro_no_gates_info),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        toStation.gates.forEach { gate ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                    ) {
                                        Text(
                                            text = gate.gateName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                    Text(
                                        text = gate.landmark.ifBlank { "Station Exit" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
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
private fun FareMetricBadge(
    label: String,
    value: String,
    highlight: Boolean,
) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (highlight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun InterchangeTransferCard(
    stationName: String,
    toLineName: String,
    toLineColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = toLineColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, toLineColor.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.SwapHoriz,
                contentDescription = null,
                tint = toLineColor,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Interchange at $stationName",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "Change to $toLineName (~4 min walk)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun WalkTransferCard(leg: MetroJourneyLegDto) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.DirectionsWalk,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${leg.fromStationName} → ${leg.toStationName} (~${leg.durationMinutes} min walk)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                if (leg.directionHeadsign.isNotBlank()) {
                    Text(
                        text = leg.directionHeadsign,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetroLegTrackCard(
    leg: MetroJourneyLegDto,
    isFirstLeg: Boolean,
    isLastLeg: Boolean,
    currentStationId: String? = null,
    passedStationIds: Set<String> = emptySet(),
    onStationTap: (String) -> Unit,
) {
    val lineColor = parseMetroColor(leg.colorHex)
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, lineColor.copy(alpha = 0.45f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Line Banner Header
            Surface(
                color = lineColor.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DirectionsSubway,
                        contentDescription = null,
                        tint = lineColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = leg.lineName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        if (leg.directionHeadsign.isNotBlank()) {
                            Text(
                                text = leg.directionHeadsign,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = "${leg.stopsCount} stops • ${leg.durationMinutes}m",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = lineColor,
                    )
                }
            }

            // Vertical Track of Stops
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                leg.stops.forEachIndexed { idx, stop ->
                    val isStart = idx == 0
                    val isEnd = idx == leg.stops.lastIndex
                    val isEndpoint = isStart || isEnd
                    val isCurrent = stop.stopId == currentStationId
                    val isPassed = !isCurrent && stop.stopId in passedStationIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clickable { onStationTap(stop.stopId) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Left Rail Spine + Node Dot
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(modifier = Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .width(5.dp)
                                        .weight(1f)
                                        .background(if (isStart) Color.Transparent else if (isPassed) Color.Gray.copy(alpha = 0.45f) else lineColor),
                                )
                                Box(
                                    modifier = Modifier
                                        .width(5.dp)
                                        .weight(1f)
                                        .background(if (isEnd) Color.Transparent else if (isPassed) Color.Gray.copy(alpha = 0.45f) else lineColor),
                                )
                            }
                            if (isCurrent) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Celadon)
                                        .padding(3.dp)
                                        .clip(CircleShape)
                                        .background(DeepGreenAccent),
                                )
                            } else if (isEndpoint || stop.isInterchange) {
                                Box(
                                    modifier = Modifier
                                        .size(if (isEndpoint) 16.dp else 13.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                        .padding(2.5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isPassed -> Color.Gray.copy(alpha = 0.6f)
                                                isFirstLeg && isStart -> Color(0xFF16A34A)
                                                isLastLeg && isEnd -> Color(0xFFDC2626)
                                                else -> lineColor
                                            }
                                        ),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(if (isPassed) Color.Gray.copy(alpha = 0.5f) else lineColor),
                                )
                            }
                        }

                        Spacer(Modifier.width(8.dp))

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = if (isEndpoint || isCurrent) 9.dp else 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stop.name,
                                        style = if (isEndpoint || isCurrent) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isEndpoint || stop.isInterchange || isCurrent) FontWeight.ExtraBold else FontWeight.Medium,
                                        color = if (isPassed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (isCurrent) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Celadon,
                                        ) {
                                            Text(
                                                text = stringResource(R.string.badge_current),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = DeepInk,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                    stop.doorSide?.let { ds ->
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                        ) {
                                            Text(
                                                text = if (ds.equals("RIGHT", ignoreCase = true)) "R" else "L",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                                if (isFirstLeg && isStart) {
                                    Text(
                                        text = "Board here",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF16A34A),
                                        fontWeight = FontWeight.Bold,
                                    )
                                } else if (isLastLeg && isEnd) {
                                    Text(
                                        text = "Destination • Exit here",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFDC2626),
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            Text(
                                text = "+${stop.cumulativeMinutes}m",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (!isEnd) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
                            modifier = Modifier.padding(start = 36.dp),
                        )
                    }
                }
            }
        }
    }
}

private const val MJ_LINE_CASING_LAYER = "cz-mj-line-casing-layer"
private const val MJ_LINE_SRC = "cz-mj-line-src"
private const val MJ_LINE_LAYER = "cz-mj-line-layer"
private const val MJ_WALK_SRC = "cz-mj-walk-src"
private const val MJ_WALK_LAYER = "cz-mj-walk-layer"
private const val MJ_PASSED_SRC = "cz-mj-passed-src"
private const val MJ_PASSED_LAYER = "cz-mj-passed-layer"
private const val MJ_STOP_SRC = "cz-mj-stop-src"
private const val MJ_STOP_LAYER = "cz-mj-stop-layer"
private const val MJ_INTERCHANGE_SRC = "cz-mj-interchange-src"
private const val MJ_INTERCHANGE_OUTER_LAYER = "cz-mj-interchange-outer-layer"
private const val MJ_INTERCHANGE_INNER_LAYER = "cz-mj-interchange-inner-layer"
private const val MJ_TRANSFER_SRC = "cz-mj-transfer-src"
private const val MJ_TRANSFER_HALO_LAYER = "cz-mj-transfer-halo-layer"
private const val MJ_TRANSFER_RING_LAYER = "cz-mj-transfer-ring-layer"
private const val MJ_TRANSFER_DOT_LAYER = "cz-mj-transfer-dot-layer"
private const val MJ_TRANSFER_PIN_SRC = "cz-mj-transfer-pin-src"
private const val MJ_TRANSFER_PIN_LAYER = "cz-mj-transfer-pin-layer"
private const val MJ_LIVE_SRC = "cz-mj-live-src"
private const val MJ_LIVE_RING_LAYER = "cz-mj-live-ring-layer"
private const val MJ_LIVE_DOT_LAYER = "cz-mj-live-dot-layer"
private const val MJ_PIN_SRC = "cz-mj-pin-src"
private const val MJ_PIN_LAYER = "cz-mj-pin-layer"

@Composable
private fun MetroDelhiMapOverlayView(
    route: MetroJourneyRouteOptionDto,
    fromStation: MetroStationDetailsResponse,
    toStation: MetroStationDetailsResponse,
    unifiedRoute: JourneyRouteOptionDto? = null,
    estimate: JourneyEstimateSnapshot? = null,
    is3dNavigation: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val isDark = LocalIsDarkTheme.current
    val routeKey = "${route.routeId}_${fromStation.stopId}_${toStation.stopId}"

    val latestRoute by rememberUpdatedState(route)
    val latestRouteKey by rememberUpdatedState(routeKey)
    val latestFrom by rememberUpdatedState(fromStation)
    val latestTo by rememberUpdatedState(toStation)
    val latestUnified by rememberUpdatedState(unifiedRoute)
    val latestEstimate by rememberUpdatedState(estimate)
    val latestIs3d by rememberUpdatedState(is3dNavigation)
    val latestIsDark by rememberUpdatedState(isDark)

    val livePos = remember(unifiedRoute, estimate) {
        val uRoute = unifiedRoute ?: return@remember null
        resolveJourneyBusPosition(uRoute, estimate)
    }
    val splitLines = remember(unifiedRoute, estimate?.estimatedDistM, estimate?.currentStopIndex) {
        val uRoute = unifiedRoute ?: return@remember null
        splitJourneyPolyline(uRoute, estimate?.estimatedDistM ?: 0.0, estimate?.currentStopIndex ?: 0)
    }
    val latestLivePos by rememberUpdatedState(livePos)
    val latestSplit by rememberUpdatedState(splitLines)

    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var activeStyleRef by remember { mutableStateOf<Style?>(null) }
    var lastFittedRouteKey by remember { mutableStateOf<String?>(null) }
    var was3dNavigation by remember { mutableStateOf(is3dNavigation) }

    val styleUrl = if (isDark) OPENFREEMAP_DARK_STYLE else OPENFREEMAP_LIBERTY_STYLE
    val mapView = rememberManagedMapView(styleUrl = styleUrl)

    fun apply3dNavCamera(map: MapLibreMap, animate: Boolean) {
        val rawPos = latestLivePos ?: (latestFrom.lat to latestFrom.lon)
        if (rawPos.first == 0.0 && rawPos.second == 0.0) return
        val uRoute = latestUnified
        val bearing = if (uRoute != null) {
            computeForwardBearingDeg(
                route = uRoute,
                estimatedDistM = latestEstimate?.estimatedDistM ?: 0.0,
                currentStopIndex = latestEstimate?.currentStopIndex ?: 0,
            )
        } else {
            0.0
        }
        fun move3d() {
            val topPad = (mapView.height * 0.42).coerceAtLeast(180.0)
            val camPos = CameraPosition.Builder()
                .target(clampLatLngToDelhiNcr(rawPos.first, rawPos.second))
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

    fun fitCamera(map: MapLibreMap, animate: Boolean, markFitted: Boolean = true) {
        val stopPts = latestRoute.legs.flatMap { lg ->
            lg.stops.filter { it.lat != 0.0 && it.lon != 0.0 }
                .map { clampLatLngToDelhiNcr(it.lat, it.lon) }
        }
        val polyPts = latestRoute.legs.flatMap { lg ->
            lg.polyline.mapNotNull { p ->
                if (p.size >= 2 && (p[0] != 0.0 || p[1] != 0.0)) {
                    clampLatLngToDelhiNcr(p[0], p[1])
                } else {
                    null
                }
            }
        }
        val fallbackPts = listOfNotNull(
            if (latestFrom.lat != 0.0 || latestFrom.lon != 0.0) clampLatLngToDelhiNcr(latestFrom.lat, latestFrom.lon) else null,
            if (latestTo.lat != 0.0 || latestTo.lon != 0.0) clampLatLngToDelhiNcr(latestTo.lat, latestTo.lon) else null,
        )
        val pts = (stopPts + polyPts).ifEmpty { fallbackPts }
        if (pts.isEmpty()) return

        fun applyUpdate() {
            // Reset any prior 3D tilt/bearing/padding so bounds fit cleanly on the route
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
            val padPx = with(density) { 56.dp.roundToPx() }
            val update = if (pts.size >= 2) {
                val bounds = LatLngBounds.Builder().includes(pts).build()
                CameraUpdateFactory.newLatLngBounds(bounds, padPx, padPx, padPx, padPx)
            } else {
                CameraUpdateFactory.newLatLngZoom(pts.first(), 13.5)
            }
            if (animate) map.animateCamera(update, 420) else map.moveCamera(update)
            if (markFitted) {
                lastFittedRouteKey = latestRouteKey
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

    fun syncStyle(style: Style) {
        if (!style.isFullyLoaded) return

        // 1. Metro leg polylines colored strictly per leg line color (fallback to stop coords if polyline omitted)
        val metroLineFeatures = latestRoute.legs
            .filter { it.kind != "WALK" }
            .mapNotNull { lg ->
                val rawPts = lg.polyline.mapNotNull { p ->
                    if (p.size >= 2 && (p[0] != 0.0 || p[1] != 0.0)) Point.fromLngLat(p[1], p[0]) else null
                }.ifEmpty {
                    lg.stops.filter { it.lat != 0.0 && it.lon != 0.0 }
                        .map { Point.fromLngLat(it.lon, it.lat) }
                }
                if (rawPts.size < 2) return@mapNotNull null
                val colorHex = lg.colorHex.takeIf { it.isNotBlank() } ?: "#0284C7"
                Feature.fromGeometry(LineString.fromLngLats(rawPts)).apply {
                    addStringProperty("color", colorHex)
                }
            }
        val lineFc = FeatureCollection.fromFeatures(metroLineFeatures)
        val casingColor = if (latestIsDark) "#0B1220" else "#FFFFFF"
        val exLineSrc = style.getSourceAs<GeoJsonSource>(MJ_LINE_SRC)
        if (exLineSrc != null) {
            exLineSrc.setGeoJson(lineFc)
            style.getLayerAs<LineLayer>(MJ_LINE_CASING_LAYER)?.setProperties(
                PropertyFactory.lineColor(casingColor),
            )
            style.getLayerAs<LineLayer>(MJ_LINE_LAYER)?.setProperties(
                PropertyFactory.lineOpacity(if (latestSplit != null) 0.92f else 1.0f),
            )
        } else {
            style.addSource(GeoJsonSource(MJ_LINE_SRC, lineFc))
            style.addLayer(
                LineLayer(MJ_LINE_CASING_LAYER, MJ_LINE_SRC).withProperties(
                    PropertyFactory.lineColor(casingColor),
                    PropertyFactory.lineWidth(8.5f),
                    PropertyFactory.lineOpacity(0.92f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
            style.addLayer(
                LineLayer(MJ_LINE_LAYER, MJ_LINE_SRC).withProperties(
                    PropertyFactory.lineColor(Expression.toColor(Expression.get("color"))),
                    PropertyFactory.lineWidth(5.8f),
                    PropertyFactory.lineOpacity(if (latestSplit != null) 0.92f else 1.0f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
        }

        // 1b. Walk transfer legs (dashed)
        val walkFeatures = latestRoute.legs
            .filter { it.kind == "WALK" }
            .mapNotNull { lg ->
                val rawPts = lg.polyline.mapNotNull { p ->
                    if (p.size >= 2 && (p[0] != 0.0 || p[1] != 0.0)) Point.fromLngLat(p[1], p[0]) else null
                }.ifEmpty {
                    lg.stops.filter { it.lat != 0.0 && it.lon != 0.0 }
                        .map { Point.fromLngLat(it.lon, it.lat) }
                }
                if (rawPts.size < 2) return@mapNotNull null
                Feature.fromGeometry(LineString.fromLngLats(rawPts))
            }
        val walkFc = FeatureCollection.fromFeatures(walkFeatures)
        val exWalkSrc = style.getSourceAs<GeoJsonSource>(MJ_WALK_SRC)
        if (exWalkSrc != null) {
            exWalkSrc.setGeoJson(walkFc)
        } else {
            style.addSource(GeoJsonSource(MJ_WALK_SRC, walkFc))
            style.addLayer(
                LineLayer(MJ_WALK_LAYER, MJ_WALK_SRC).withProperties(
                    PropertyFactory.lineColor("#F59E0B"),
                    PropertyFactory.lineWidth(4.2f),
                    PropertyFactory.lineDasharray(arrayOf(1.8f, 1.8f)),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
        }

        // 1c. Subtle dimmed overlay for passed polyline segment during live Metro navigation
        val passedCoords = latestSplit?.passed.orEmpty()
        val passedFc = if (passedCoords.size >= 2) {
            val pts = passedCoords.map { (lat, lon) -> Point.fromLngLat(lon, lat) }
            FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(pts)))
        } else {
            FeatureCollection.fromFeatures(emptyList())
        }
        val exPassedSrc = style.getSourceAs<GeoJsonSource>(MJ_PASSED_SRC)
        if (exPassedSrc != null) {
            exPassedSrc.setGeoJson(passedFc)
        } else {
            style.addSource(GeoJsonSource(MJ_PASSED_SRC, passedFc))
            style.addLayer(
                LineLayer(MJ_PASSED_LAYER, MJ_PASSED_SRC).withProperties(
                    PropertyFactory.lineColor("#94A3B8"),
                    PropertyFactory.lineWidth(5.8f),
                    PropertyFactory.lineOpacity(0.45f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
        }

        // 2. Stops split into Regular vs Network Interchange vs Route Transfer Interchange
        val transferStopIds = HashSet<String>()
        latestRoute.legs.forEachIndexed { legIdx, lg ->
            if (legIdx > 0 && lg.fromStationId.isNotBlank()) {
                transferStopIds.add(lg.fromStationId)
            }
            if (legIdx < latestRoute.legs.lastIndex && lg.toStationId.isNotBlank()) {
                transferStopIds.add(lg.toStationId)
            }
        }
        transferStopIds.remove(latestFrom.stopId)
        transferStopIds.remove(latestTo.stopId)

        val regularFeatures = mutableListOf<Feature>()
        val interchangeFeatures = mutableListOf<Feature>()
        val transferFeatures = mutableListOf<Feature>()
        val transferPinFeatures = mutableListOf<Feature>()
        val seenStops = HashSet<String>()

        latestRoute.legs.forEach { lg ->
            val colorHex = lg.colorHex.takeIf { it.isNotBlank() } ?: "#0284C7"
            lg.stops.forEach { st ->
                if (st.lat == 0.0 && st.lon == 0.0) return@forEach
                if (!seenStops.add(st.stopId)) return@forEach
                val pt = Point.fromLngLat(st.lon, st.lat)
                val isRouteTransfer = st.stopId in transferStopIds
                when {
                    isRouteTransfer -> {
                        transferFeatures.add(
                            Feature.fromGeometry(pt).apply {
                                addStringProperty("color", colorHex)
                            }
                        )
                        val pinId = "cz-mj-xfer-${st.stopId}"
                        if (style.getImage(pinId) == null) {
                            style.addImage(
                                pinId,
                                createMapPointerPillBitmap(
                                    label = "⇄ ${st.name}",
                                    fillHex = "#FEF3C7",
                                    borderHex = "#D97706",
                                    strokeDp = 2.0f,
                                    densityScale = density.density,
                                ),
                            )
                        }
                        transferPinFeatures.add(
                            Feature.fromGeometry(pt).apply {
                                addStringProperty("icon", pinId)
                            }
                        )
                    }
                    st.isInterchange -> {
                        interchangeFeatures.add(
                            Feature.fromGeometry(pt).apply {
                                addStringProperty("color", colorHex)
                            }
                        )
                    }
                    else -> {
                        regularFeatures.add(
                            Feature.fromGeometry(pt).apply {
                                addStringProperty("color", colorHex)
                            }
                        )
                    }
                }
            }
        }

        val stopFc = FeatureCollection.fromFeatures(regularFeatures)
        val exStopSrc = style.getSourceAs<GeoJsonSource>(MJ_STOP_SRC)
        if (exStopSrc != null) {
            exStopSrc.setGeoJson(stopFc)
        } else {
            style.addSource(GeoJsonSource(MJ_STOP_SRC, stopFc))
            style.addLayer(
                CircleLayer(MJ_STOP_LAYER, MJ_STOP_SRC).withProperties(
                    PropertyFactory.circleRadius(4.8f),
                    PropertyFactory.circleColor("#FFFFFF"),
                    PropertyFactory.circleStrokeColor(Expression.toColor(Expression.get("color"))),
                    PropertyFactory.circleStrokeWidth(2.3f),
                ),
            )
        }

        val interchangeFc = FeatureCollection.fromFeatures(interchangeFeatures)
        val interchangeStroke = if (latestIsDark) "#F8FAFC" else "#0F172A"
        val exInterSrc = style.getSourceAs<GeoJsonSource>(MJ_INTERCHANGE_SRC)
        if (exInterSrc != null) {
            exInterSrc.setGeoJson(interchangeFc)
            style.getLayerAs<CircleLayer>(MJ_INTERCHANGE_OUTER_LAYER)?.setProperties(
                PropertyFactory.circleStrokeColor(interchangeStroke),
            )
        } else {
            style.addSource(GeoJsonSource(MJ_INTERCHANGE_SRC, interchangeFc))
            style.addLayer(
                CircleLayer(MJ_INTERCHANGE_OUTER_LAYER, MJ_INTERCHANGE_SRC).withProperties(
                    PropertyFactory.circleRadius(8.0f),
                    PropertyFactory.circleColor("#FFFFFF"),
                    PropertyFactory.circleStrokeColor(interchangeStroke),
                    PropertyFactory.circleStrokeWidth(2.6f),
                ),
            )
            style.addLayer(
                CircleLayer(MJ_INTERCHANGE_INNER_LAYER, MJ_INTERCHANGE_SRC).withProperties(
                    PropertyFactory.circleRadius(4.0f),
                    PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
                ),
            )
        }

        val transferFc = FeatureCollection.fromFeatures(transferFeatures)
        val exXferSrc = style.getSourceAs<GeoJsonSource>(MJ_TRANSFER_SRC)
        if (exXferSrc != null) {
            exXferSrc.setGeoJson(transferFc)
        } else {
            style.addSource(GeoJsonSource(MJ_TRANSFER_SRC, transferFc))
            style.addLayer(
                CircleLayer(MJ_TRANSFER_HALO_LAYER, MJ_TRANSFER_SRC).withProperties(
                    PropertyFactory.circleRadius(13.5f),
                    PropertyFactory.circleColor("#FACC15"),
                    PropertyFactory.circleOpacity(0.45f),
                ),
            )
            style.addLayer(
                CircleLayer(MJ_TRANSFER_RING_LAYER, MJ_TRANSFER_SRC).withProperties(
                    PropertyFactory.circleRadius(9.2f),
                    PropertyFactory.circleColor("#FFFFFF"),
                    PropertyFactory.circleStrokeColor("#B45309"),
                    PropertyFactory.circleStrokeWidth(3.0f),
                ),
            )
            style.addLayer(
                CircleLayer(MJ_TRANSFER_DOT_LAYER, MJ_TRANSFER_SRC).withProperties(
                    PropertyFactory.circleRadius(4.6f),
                    PropertyFactory.circleColor("#F59E0B"),
                ),
            )
        }

        val transferPinFc = FeatureCollection.fromFeatures(transferPinFeatures)
        val exXferPinSrc = style.getSourceAs<GeoJsonSource>(MJ_TRANSFER_PIN_SRC)
        if (exXferPinSrc != null) {
            exXferPinSrc.setGeoJson(transferPinFc)
        } else {
            style.addSource(GeoJsonSource(MJ_TRANSFER_PIN_SRC, transferPinFc))
            style.addLayer(
                SymbolLayer(MJ_TRANSFER_PIN_LAYER, MJ_TRANSFER_PIN_SRC).withProperties(
                    PropertyFactory.iconImage(Expression.get("icon")),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    PropertyFactory.iconOffset(arrayOf(0f, -10f)),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                ),
            )
        }

        // 3. Start & Destination label pins
        val startImgId = "cz-mj-start-img-${latestFrom.stopId}"
        val endImgId = "cz-mj-end-img-${latestTo.stopId}"
        if (style.getImage(startImgId) == null) {
            style.addImage(
                startImgId,
                createMapPointerPillBitmap(
                    label = latestFrom.name,
                    fillHex = "#B9FBC0",
                    borderHex = "#15803D",
                    strokeDp = 2.0f,
                    densityScale = density.density,
                ),
            )
        }
        if (style.getImage(endImgId) == null) {
            style.addImage(
                endImgId,
                createMapPointerPillBitmap(
                    label = latestTo.name,
                    fillHex = "#FECACA",
                    borderHex = "#B91C1C",
                    strokeDp = 2.0f,
                    densityScale = density.density,
                ),
            )
        }
        val pinFeatures = listOf(
            Feature.fromGeometry(Point.fromLngLat(latestFrom.lon, latestFrom.lat)).apply {
                addStringProperty("icon", startImgId)
            },
            Feature.fromGeometry(Point.fromLngLat(latestTo.lon, latestTo.lat)).apply {
                addStringProperty("icon", endImgId)
            },
        )
        val pinFc = FeatureCollection.fromFeatures(pinFeatures)
        val exPinSrc = style.getSourceAs<GeoJsonSource>(MJ_PIN_SRC)
        if (exPinSrc != null) {
            exPinSrc.setGeoJson(pinFc)
        } else {
            style.addSource(GeoJsonSource(MJ_PIN_SRC, pinFc))
            style.addLayer(
                SymbolLayer(MJ_PIN_LAYER, MJ_PIN_SRC).withProperties(
                    PropertyFactory.iconImage(Expression.get("icon")),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    PropertyFactory.iconOffset(arrayOf(0f, -6f)),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                ),
            )
        }

        // 4. Live Metro train position marker
        val liveFc = latestLivePos?.let { (lat, lon) ->
            FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(lon, lat)))
        } ?: FeatureCollection.fromFeatures(emptyList())
        val exLiveSrc = style.getSourceAs<GeoJsonSource>(MJ_LIVE_SRC)
        if (exLiveSrc != null) {
            exLiveSrc.setGeoJson(liveFc)
        } else {
            style.addSource(GeoJsonSource(MJ_LIVE_SRC, liveFc))
            style.addLayer(
                CircleLayer(MJ_LIVE_RING_LAYER, MJ_LIVE_SRC).withProperties(
                    PropertyFactory.circleRadius(13.0f),
                    PropertyFactory.circleColor("#0EA5E9"),
                    PropertyFactory.circleOpacity(0.28f),
                ),
            )
            style.addLayer(
                CircleLayer(MJ_LIVE_DOT_LAYER, MJ_LIVE_SRC).withProperties(
                    PropertyFactory.circleRadius(7.5f),
                    PropertyFactory.circleColor("#0284C7"),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                    PropertyFactory.circleStrokeWidth(2.8f),
                ),
            )
        }
    }

    LaunchedEffect(styleUrl, mapLibreRef) {
        val map = mapLibreRef ?: return@LaunchedEffect
        activeStyleRef = null
        map.setStyle(Style.Builder().fromUri(styleUrl)) { loadedStyle ->
            activeStyleRef = loadedStyle
            syncStyle(loadedStyle)
            if (latestIs3d) {
                apply3dNavCamera(map, animate = false)
            } else {
                fitCamera(map, animate = false)
            }
        }
    }

    LaunchedEffect(routeKey, activeStyleRef, livePos, splitLines) {
        val style = activeStyleRef
        val map = mapLibreRef
        if (style != null && style.isFullyLoaded) {
            syncStyle(style)
        }
        if (map != null) {
            if (is3dNavigation) {
                apply3dNavCamera(map, animate = true)
            } else if (lastFittedRouteKey != routeKey) {
                fitCamera(map, animate = lastFittedRouteKey != null)
            }
        }
    }

    LaunchedEffect(is3dNavigation, mapLibreRef) {
        val map = mapLibreRef ?: return@LaunchedEffect
        map.uiSettings.isRotateGesturesEnabled = is3dNavigation
        map.uiSettings.isTiltGesturesEnabled = is3dNavigation
        if (is3dNavigation) {
            apply3dNavCamera(map, animate = true)
        } else if (was3dNavigation) {
            fitCamera(map, animate = true)
        }
        was3dNavigation = is3dNavigation
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        configureDelhiNcrMap(map)
                        map.uiSettings.isRotateGesturesEnabled = latestIs3d
                        map.uiSettings.isTiltGesturesEnabled = latestIs3d
                        map.uiSettings.isAttributionEnabled = false
                        map.uiSettings.isLogoEnabled = false
                        // Frame the route immediately even before vector tiles finish loading
                        if (latestIs3d) {
                            apply3dNavCamera(map, animate = false)
                        } else {
                            fitCamera(map, animate = false, markFitted = false)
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
                mapLibreRef?.let {
                    if (is3dNavigation) apply3dNavCamera(it, animate = true)
                    else fitCamera(it, animate = true)
                }
            },
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.MyLocation,
                contentDescription = stringResource(R.string.cd_center_map),
            )
        }
    }
}

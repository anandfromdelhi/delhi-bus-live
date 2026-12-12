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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.cityzip.live.model.MetroJourneyLegDto
import com.cityzip.live.model.MetroJourneyResponse
import com.cityzip.live.model.MetroJourneyRouteOptionDto
import com.cityzip.live.model.MetroJourneyViewMode
import com.cityzip.live.model.MetroSchematicResponse
import com.cityzip.live.model.MetroStationDetailsResponse
import com.cityzip.live.ui.corridor.OPENFREEMAP_DARK_STYLE
import com.cityzip.live.ui.corridor.OPENFREEMAP_LIBERTY_STYLE
import com.cityzip.live.ui.corridor.clampLatLngToDelhiNcr
import com.cityzip.live.ui.corridor.configureDelhiNcrMap
import com.cityzip.live.ui.corridor.createMapPointerPillBitmap
import com.cityzip.live.ui.corridor.rememberManagedMapView
import com.cityzip.live.ui.theme.LocalIsDarkTheme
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

@Composable
fun MetroJourneyResultScreen(
    response: MetroJourneyResponse,
    schematic: MetroSchematicResponse?,
    selectedRouteIndex: Int,
    viewMode: MetroJourneyViewMode,
    onSelectRouteOption: (Int) -> Unit,
    onSelectViewMode: (MetroJourneyViewMode) -> Unit,
    onStationTap: (String) -> Unit,
    onBack: () -> Unit,
) {
    val routes = response.routes
    val activeRoute = routes.getOrElse(selectedRouteIndex) { routes.firstOrNull() }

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
                }

                // Alternative Route Options Selector (Fastest / Fewest Interchanges / Alternative)
                if (routes.size > 1) {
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
                        onStationTap = onStationTap,
                    )
                }
                MetroJourneyViewMode.SIMPLIFIED_MAP -> {
                    if (schematic != null) {
                        MetroSchematicCanvas(
                            schematic = schematic,
                            highlightedRoute = activeRoute,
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
                    MetroDelhiMapOverlayView(
                        route = activeRoute,
                        fromStation = response.fromStation,
                        toStation = response.toStation,
                        modifier = Modifier.fillMaxSize(),
                    )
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
                                        .background(if (isStart) Color.Transparent else lineColor),
                                )
                                Box(
                                    modifier = Modifier
                                        .width(5.dp)
                                        .weight(1f)
                                        .background(if (isEnd) Color.Transparent else lineColor),
                                )
                            }
                            if (isEndpoint || stop.isInterchange) {
                                Box(
                                    modifier = Modifier
                                        .size(if (isEndpoint) 16.dp else 13.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                        .padding(2.5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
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
                                        .background(lineColor),
                                )
                            }
                        }

                        Spacer(Modifier.width(8.dp))

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = if (isEndpoint) 9.dp else 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stop.name,
                                    style = if (isEndpoint) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isEndpoint || stop.isInterchange) FontWeight.ExtraBold else FontWeight.Medium,
                                )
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

private const val MJ_LINE_SRC = "cz-mj-line-src"
private const val MJ_LINE_LAYER = "cz-mj-line-layer"
private const val MJ_STOP_SRC = "cz-mj-stop-src"
private const val MJ_STOP_LAYER = "cz-mj-stop-layer"
private const val MJ_PIN_SRC = "cz-mj-pin-src"
private const val MJ_PIN_LAYER = "cz-mj-pin-layer"

@Composable
private fun MetroDelhiMapOverlayView(
    route: MetroJourneyRouteOptionDto,
    fromStation: MetroStationDetailsResponse,
    toStation: MetroStationDetailsResponse,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val isDark = LocalIsDarkTheme.current

    val latestRoute by rememberUpdatedState(route)
    val latestFrom by rememberUpdatedState(fromStation)
    val latestTo by rememberUpdatedState(toStation)

    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var activeStyleRef by remember { mutableStateOf<Style?>(null) }
    var lastFittedRouteId by remember { mutableStateOf<String?>(null) }

    val styleUrl = if (isDark) OPENFREEMAP_DARK_STYLE else OPENFREEMAP_LIBERTY_STYLE
    val mapView = rememberManagedMapView(styleUrl = styleUrl)

    fun fitCamera(map: MapLibreMap, animate: Boolean) {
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
            val padPx = with(density) { 56.dp.roundToPx() }
            val update = if (pts.size >= 2) {
                val bounds = LatLngBounds.Builder().includes(pts).build()
                CameraUpdateFactory.newLatLngBounds(bounds, padPx, padPx, padPx, padPx)
            } else {
                CameraUpdateFactory.newLatLngZoom(pts.first(), 13.5)
            }
            if (animate) map.animateCamera(update, 420) else map.moveCamera(update)
            lastFittedRouteId = latestRoute.routeId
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

        val lineFeatures = latestRoute.legs.mapNotNull { lg ->
            val pts = lg.polyline.mapNotNull { p ->
                if (p.size >= 2) Point.fromLngLat(p[1], p[0]) else null
            }
            if (pts.size < 2) return@mapNotNull null
            Feature.fromGeometry(LineString.fromLngLats(pts)).apply {
                addStringProperty("color", lg.colorHex)
            }
        }
        val lineFc = FeatureCollection.fromFeatures(lineFeatures)
        val exLineSrc = style.getSourceAs<GeoJsonSource>(MJ_LINE_SRC)
        if (exLineSrc != null) {
            exLineSrc.setGeoJson(lineFc)
        } else {
            style.addSource(GeoJsonSource(MJ_LINE_SRC, lineFc))
            style.addLayer(
                LineLayer(MJ_LINE_LAYER, MJ_LINE_SRC).withProperties(
                    PropertyFactory.lineColor(Expression.get("color")),
                    PropertyFactory.lineWidth(5.5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
        }

        val stopFeatures = latestRoute.legs.flatMap { lg ->
            lg.stops.filter { it.lat != 0.0 && it.lon != 0.0 }.map { st ->
                Feature.fromGeometry(Point.fromLngLat(st.lon, st.lat)).apply {
                    addStringProperty("color", lg.colorHex)
                }
            }
        }
        val stopFc = FeatureCollection.fromFeatures(stopFeatures)
        val exStopSrc = style.getSourceAs<GeoJsonSource>(MJ_STOP_SRC)
        if (exStopSrc != null) {
            exStopSrc.setGeoJson(stopFc)
        } else {
            style.addSource(GeoJsonSource(MJ_STOP_SRC, stopFc))
            style.addLayer(
                CircleLayer(MJ_STOP_LAYER, MJ_STOP_SRC).withProperties(
                    PropertyFactory.circleRadius(5.2f),
                    PropertyFactory.circleColor("#FFFFFF"),
                    PropertyFactory.circleStrokeColor(Expression.get("color")),
                    PropertyFactory.circleStrokeWidth(2.4f),
                ),
            )
        }

        // Start & Destination label pins
        val startImgId = "cz-mj-start-img"
        val endImgId = "cz-mj-end-img"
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
    }

    LaunchedEffect(route.routeId, styleUrl) {
        val style = activeStyleRef
        val map = mapLibreRef
        if (style != null && style.isFullyLoaded) {
            syncStyle(style)
        }
        if (map != null && lastFittedRouteId != route.routeId) {
            fitCamera(map, animate = lastFittedRouteId != null)
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        mapLibreRef = map
                        configureDelhiNcrMap(map)
                        map.uiSettings.isRotateGesturesEnabled = false
                        map.uiSettings.isTiltGesturesEnabled = false
                        map.setStyle(Style.Builder().fromUri(styleUrl)) { loadedStyle ->
                            activeStyleRef = loadedStyle
                            syncStyle(loadedStyle)
                            if (lastFittedRouteId != latestRoute.routeId) {
                                fitCamera(map, animate = false)
                            }
                        }
                    }
                }
            },
            update = {
                val map = mapLibreRef ?: return@AndroidView
                if (activeStyleRef?.uri != styleUrl) {
                    map.setStyle(Style.Builder().fromUri(styleUrl)) { loadedStyle ->
                        activeStyleRef = loadedStyle
                        syncStyle(loadedStyle)
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        FloatingActionButton(
            onClick = { mapLibreRef?.let { fitCamera(it, animate = true) } },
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

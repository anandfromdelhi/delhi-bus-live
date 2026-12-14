package com.cityzip.live.ui.corridor

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.cityzip.live.ui.scanner.OcrScanMode
import com.cityzip.live.ui.scanner.OcrScannerDialog
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cityzip.live.R
import com.cityzip.live.localizedBusTypeLabel
import com.cityzip.live.model.RouteSearchItemDto
import com.cityzip.live.ui.theme.BabyBlueIce
import com.cityzip.live.ui.theme.Celadon
import com.cityzip.live.ui.theme.DeepBlueAccent
import com.cityzip.live.ui.theme.DeepGreenAccent
import com.cityzip.live.ui.theme.DeepInk

private val POPULAR_ROUTE_NUMBERS = listOf("502", "741", "764", "543", "OMS", "405", "729")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteSearchScreen(
    state: CorridorUiState,
    onQueryChanged: (String) -> Unit,
    onSelectRoute: (RouteSearchItemDto) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val uiPrefs = remember { context.getSharedPreferences("cityzip_ui_prefs", Context.MODE_PRIVATE) }
    var showScanTip by remember { mutableStateOf(!uiPrefs.getBoolean("seen_scan_bus_tip", false)) }
    var showScanner by remember { mutableStateOf(false) }

    if (showScanner) {
        OcrScannerDialog(
            mode = OcrScanMode.BUS_ROUTE,
            onResultSelected = { scanned ->
                showScanner = false
                if (showScanTip) {
                    showScanTip = false
                    uiPrefs.edit().putBoolean("seen_scan_bus_tip", true).apply()
                }
                onQueryChanged(scanned)
            },
            onDismiss = { showScanner = false },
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
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                    Text(
                        text = stringResource(R.string.route_search_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                OutlinedTextField(
                    value = state.routeSearchQuery,
                    onValueChange = onQueryChanged,
                    placeholder = { Text(stringResource(R.string.route_search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state.routeSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { onQueryChanged("") }) {
                                    Icon(Icons.Filled.Close, contentDescription = null)
                                }
                            }
                            IconButton(
                                onClick = {
                                    if (showScanTip) {
                                        showScanTip = false
                                        uiPrefs.edit().putBoolean("seen_scan_bus_tip", true).apply()
                                    }
                                    showScanner = true
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DocumentScanner,
                                    contentDescription = stringResource(R.string.cd_scan_bus_board),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
                if (showScanTip) {
                    Surface(
                        onClick = {
                            showScanTip = false
                            uiPrefs.edit().putBoolean("seen_scan_bus_tip", true).apply()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DocumentScanner,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = stringResource(R.string.scan_tip_bus_board),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_close),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
                if (state.isSearchingRoutes) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.routeSearchQuery.isBlank()) {
                item {
                    Text(
                        text = stringResource(R.string.route_search_popular),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        POPULAR_ROUTE_NUMBERS.forEach { num ->
                            AssistChip(
                                onClick = { onQueryChanged(num) },
                                label = {
                                    Text(
                                        text = num,
                                        fontWeight = FontWeight.Bold,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.DirectionsBus,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.route_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (!state.isSearchingRoutes && state.routeSearchResults.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.route_search_no_match, state.routeSearchQuery),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.routeSearchResults, key = { it.routeId }) { route ->
                    RouteSearchResultCard(
                        route = route,
                        onClick = { onSelectRoute(route) },
                    )
                }
            }
        }
    }
}

internal fun busTypeDrawableRes(busType: String): Int = when (busType) {
    "blue_electric" -> R.drawable.bus_blue_electric
    "orange_cluster" -> R.drawable.bus_orange_cluster
    "green_devi" -> R.drawable.bus_green_devi
    else -> R.drawable.bus_green_dtc
}

@Composable
private fun RouteSearchResultCard(
    route: RouteSearchItemDto,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val busTypeLabel = localizedBusTypeLabel(context, route.busType, route.busTypeLabel)
    val busDrawableRes = busTypeDrawableRes(route.busType)
    val badgeBg = when (route.busType) {
        "blue_electric" -> Color(0xFF0284C7)
        "orange_cluster" -> Color(0xFFEA580C)
        "green_devi" -> Color(0xFF16A34A)
        else -> DeepGreenAccent
    }
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(id = busDrawableRes),
                contentDescription = busTypeLabel,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 64.dp, height = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(10.dp),
                    ),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = badgeBg,
                        ) {
                            Text(
                                text = route.routeNumber,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Black,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                        Text(
                            text = busTypeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (route.liveBusCount > 0) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Celadon,
                        ) {
                            Text(
                                text = stringResource(R.string.route_live_count, route.liveBusCount),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = DeepInk,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                Text(
                    text = "${route.firstStopName} → ${route.lastStopName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.route_stops_count, route.stopCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    route.schedule?.let { sched ->
                        val hw = sched.avgHeadwayMin?.let {
                            " • " + stringResource(R.string.route_headway, it)
                        }.orEmpty()
                        Text(
                            text = "${sched.firstBusTime} – ${sched.lastBusTime}$hw",
                            style = MaterialTheme.typography.labelMedium,
                            color = DeepBlueAccent,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RouteDetailsScreen(
    state: CorridorUiState,
    onFlipDirection: () -> Unit,
    onOpenMap: () -> Unit = {},
    onScheduleAlert: () -> Unit = {},
    onBack: () -> Unit,
) {
    val details = state.selectedRouteDetails
    var selectedLiveVehicleId by remember(details?.routeId) {
        mutableStateOf(details?.activeVehicles?.firstOrNull()?.vehicleId)
    }

    val highlightedStopSeq = remember(details, selectedLiveVehicleId) {
        details?.activeVehicles
            ?.firstOrNull { it.vehicleId == selectedLiveVehicleId }
            ?.currentStopSequence
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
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
            }
        },
    ) { innerPadding ->
        when {
            state.isLoadingRouteDetails -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            state.routeDetailsError != null || details == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = state.routeDetailsError ?: stringResource(R.string.err_could_not_load_bus_details),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Schedule & Frequency card
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AccessTime,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.route_schedule_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    ScheduleMetric(
                                        label = stringResource(R.string.route_first_bus),
                                        value = details.schedule?.firstBusTime ?: "-",
                                    )
                                    ScheduleMetric(
                                        label = stringResource(R.string.route_last_bus),
                                        value = details.schedule?.lastBusTime ?: "-",
                                    )
                                    ScheduleMetric(
                                        label = stringResource(R.string.route_headway_label),
                                        value = details.schedule?.avgHeadwayMin?.let {
                                            stringResource(R.string.route_headway, it)
                                        } ?: "-",
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Button(
                            onClick = onOpenMap,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DeepGreenAccent,
                                contentColor = Color.White,
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Map,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.route_view_on_map),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onScheduleAlert,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, DeepGreenAccent.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsActive,
                                contentDescription = null,
                                tint = DeepGreenAccent,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.sched_alert_btn),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = DeepGreenAccent,
                            )
                        }
                    }

                    // Active live buses on this route
                    if (details.activeVehicles.isNotEmpty()) {
                        item {
                            Text(
                                text = "${stringResource(R.string.route_live_buses_title)} (${details.activeVehicles.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(details.activeVehicles, key = { it.vehicleId }) { v ->
                                    val selected = v.vehicleId == selectedLiveVehicleId
                                    FilterChip(
                                        selected = selected,
                                        onClick = { selectedLiveVehicleId = v.vehicleId },
                                        label = {
                                            val stopSuffix = if (v.currentStopName.isNotBlank()) " • ${v.currentStopName}" else ""
                                            Text(
                                                text = "${v.vehicleId}$stopSuffix",
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.DirectionsBus,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "${stringResource(R.string.route_stops_timeline_title)} (${details.totalStops})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }

                    items(details.stops, key = { "${it.sequence}_${it.stopId}" }) { stop ->
                        val isBusHere = highlightedStopSeq != null && stop.sequence == highlightedStopSeq
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isBusHere) 14.dp else 10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isBusHere -> Color(0xFFFACC15)
                                            stop.sequence == 1 || stop.isLastStop -> DeepGreenAccent
                                            else -> BabyBlueIce
                                        }
                                    ),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${stop.sequence}. ${stop.name}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isBusHere || stop.sequence == 1 || stop.isLastStop) {
                                        FontWeight.Bold
                                    } else {
                                        FontWeight.Normal
                                    },
                                )
                            }
                            Text(
                                text = "${stop.distanceFromStartKm} km",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

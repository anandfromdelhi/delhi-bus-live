package com.cityzip.live.ui.corridor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cityzip.live.R
import com.cityzip.live.model.MetroSchematicStationDto
import com.cityzip.live.model.PlaceSearchItemDto
import com.cityzip.live.model.StopDto
import com.cityzip.live.ui.metro.parseMetroColor
import kotlinx.coroutines.launch

internal data class AlphabeticalSection<T>(
    val letter: String,
    val items: List<T>,
)

internal fun <T> buildAlphabeticalSections(
    items: List<T>,
    nameSelector: (T) -> String,
): List<AlphabeticalSection<T>> {
    if (items.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<String, MutableList<T>>()
    items.sortedBy { nameSelector(it).trim().lowercase() }.forEach { item ->
        val first = nameSelector(item).trim().firstOrNull()?.uppercaseChar()
        val letter = if (first != null && first in 'A'..'Z') first.toString() else "#"
        grouped.getOrPut(letter) { mutableListOf() }.add(item)
    }
    return grouped.entries
        .sortedWith(compareBy<Map.Entry<String, MutableList<T>>> { it.key == "#" }.thenBy { it.key })
        .map { AlphabeticalSection(letter = it.key, items = it.value) }
}

/**
 * Tappable input-box trigger rendered on input screens (Metro planner, Bus route setup,
 * Bus journey planner) so tapping anywhere on the box opens the dedicated full-screen
 * indexed picker screen.
 */
@Composable
internal fun TappableSelectorField(
    value: String,
    placeholder: String,
    leadingIcon: ImageVector,
    leadingTint: Color,
    onClick: () -> Unit,
    onClear: (() -> Unit)? = null,
    trailingActionIcon: ImageVector? = null,
    trailingActionTint: Color = MaterialTheme.colorScheme.primary,
    trailingActionDesc: String? = null,
    onTrailingAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (value.isNotBlank()) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outline,
        ),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = leadingTint,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = value.ifBlank { placeholder },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (value.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal,
                color = if (value.isNotBlank()) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (value.isNotBlank() && onClear != null) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_clear_dest),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (trailingActionIcon != null && onTrailingAction != null) {
                IconButton(
                    onClick = onTrailingAction,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = trailingActionIcon,
                        contentDescription = trailingActionDesc,
                        tint = trailingActionTint,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AlphabetIndexRail(
    letters: List<String>,
    activeLetter: String?,
    onSelectLetter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (letters.isEmpty()) return
    var railHeightPx by remember { mutableIntStateOf(0) }
    var lastEmitted by remember { mutableStateOf<String?>(null) }

    fun emitForY(y: Float) {
        if (railHeightPx <= 0 || letters.isEmpty()) return
        val idx = ((y / railHeightPx.toFloat()) * letters.size).toInt().coerceIn(0, letters.lastIndex)
        val letter = letters[idx]
        if (letter != lastEmitted) {
            lastEmitted = letter
            onSelectLetter(letter)
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        shadowElevation = 2.dp,
        modifier = modifier
            .width(24.dp)
            .padding(vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .onSizeChanged { railHeightPx = it.height }
                .pointerInput(letters) {
                    detectVerticalDragGestures(
                        onDragStart = { offset -> emitForY(offset.y) },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            emitForY(change.position.y)
                        },
                        onDragEnd = { lastEmitted = null },
                        onDragCancel = { lastEmitted = null },
                    )
                }
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            letters.forEach { letter ->
                val isSelected = letter == activeLetter
                Text(
                    text = letter,
                    fontSize = 10.sp,
                    lineHeight = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Black else FontWeight.SemiBold,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectLetter(letter) },
                )
            }
        }
    }
}

@Composable
fun MetroStationPickerScreen(
    title: String,
    query: String,
    allStations: List<MetroSchematicStationDto>,
    filteredStations: List<MetroSchematicStationDto>,
    selectedStationId: String? = null,
    isLoadingGps: Boolean = false,
    placeSuggestions: List<PlaceSearchItemDto> = emptyList(),
    isSearchingPlaces: Boolean = false,
    onSelectPlaceSuggestion: ((PlaceSearchItemDto) -> Unit)? = null,
    onPickOnMap: ((lat: Double, lon: Double, label: String) -> Unit)? = null,
    onQueryChanged: (String) -> Unit,
    onSelectStation: (MetroSchematicStationDto) -> Unit,
    onFetchNearestGps: (() -> Unit)? = null,
    onOpenScanner: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showMapPicker by remember { mutableStateOf(false) }

    if (showMapPicker && onPickOnMap != null) {
        MapPinPickerDialog(
            title = "Pick location on map",
            onConfirm = { lat, lon, label ->
                showMapPicker = false
                onPickOnMap(lat, lon, label)
            },
            onDismiss = { showMapPicker = false },
        )
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    BackHandler(onBack = {
        focusManager.clearFocus()
        onBack()
    })

    val sections = remember(allStations) {
        buildAlphabeticalSections(allStations) { it.name }
    }
    val sectionIndexMap = remember(sections) {
        val map = LinkedHashMap<String, Int>()
        var itemIdx = 1 // index 0 is the "All Metro Stations (A-Z)" count header
        sections.forEach { sec ->
            map[sec.letter] = itemIdx
            itemIdx += 1 + sec.items.size
        }
        map
    }
    var activeLetter by remember(sections) { mutableStateOf(sections.firstOrNull()?.letter) }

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
                        IconButton(onClick = {
                            focusManager.clearFocus()
                            onBack()
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onPickOnMap != null) {
                            IconButton(onClick = {
                                focusManager.clearFocus()
                                showMapPicker = true
                            }) {
                                Icon(
                                    imageVector = Icons.Filled.Map,
                                    contentDescription = "Pick on map",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        if (onFetchNearestGps != null) {
                            IconButton(onClick = {
                                focusManager.clearFocus()
                                onFetchNearestGps()
                            }) {
                                if (isLoadingGps) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.MyLocation,
                                        contentDescription = stringResource(R.string.metro_nearest_gps),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChanged,
                    placeholder = { Text("Search station, area, or landmark…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { onQueryChanged("") }) {
                                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_clear_start))
                                }
                            }
                            if (onOpenScanner != null) {
                                IconButton(onClick = onOpenScanner) {
                                    Icon(
                                        imageVector = Icons.Filled.DocumentScanner,
                                        contentDescription = stringResource(R.string.cd_scan_metro_sign),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .focusRequester(focusRequester),
                )
                if (isLoadingGps || isSearchingPlaces) {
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
            if (query.isNotBlank()) {
                val showPlaceHits = onSelectPlaceSuggestion != null && placeSuggestions.isNotEmpty()
                if (showPlaceHits) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 6.dp),
                    ) {
                        items(placeSuggestions, key = { "mpl_${it.kind}_${it.stopId}_${it.placeId}_${it.lat}" }) { item ->
                            PlaceSearchItemRow(
                                item = item,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    focusManager.clearFocus()
                                    onSelectPlaceSuggestion?.invoke(item)
                                },
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        }
                    }
                } else if (filteredStations.isEmpty() && !isSearchingPlaces) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Text(
                            text = stringResource(R.string.picker_no_stations_match),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 6.dp),
                    ) {
                        items(filteredStations, key = { "srch_${it.stopId}" }) { st ->
                            MetroStationPickerRow(
                                station = st,
                                isSelected = st.stopId == selectedStationId,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    focusManager.clearFocus()
                                    onSelectStation(st)
                                },
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        }
                    }
                }
            } else {
                Row(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        item(key = "hdr_all_count") {
                            Text(
                                text = stringResource(R.string.picker_all_stations_indexed, allStations.size),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        sections.forEach { sec ->
                            item(key = "sec_hdr_${sec.letter}") {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = sec.letter,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                                    )
                                }
                            }
                            items(sec.items, key = { "idx_${sec.letter}_${it.stopId}" }) { st ->
                                MetroStationPickerRow(
                                    station = st,
                                    isSelected = st.stopId == selectedStationId,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        focusManager.clearFocus()
                                        onSelectStation(st)
                                    },
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            }
                        }
                    }

                    if (sections.size > 1) {
                        AlphabetIndexRail(
                            letters = sections.map { it.letter },
                            activeLetter = activeLetter,
                            onSelectLetter = { letter ->
                                activeLetter = letter
                                val targetIdx = sectionIndexMap[letter]
                                if (targetIdx != null) {
                                    scope.launch { listState.scrollToItem(targetIdx) }
                                }
                            },
                            modifier = Modifier.padding(end = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetroStationPickerRow(
    station: MetroSchematicStationDto,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            station.lines.forEach { ln ->
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(parseMetroColor(ln.colorHex)),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = station.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = station.lines.joinToString(" • ") { it.name },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (station.isInterchange) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    text = stringResource(R.string.metro_station_interchange),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
fun PlaceSearchItemRow(
    item: PlaceSearchItemDto,
    onClick: () -> Unit,
) {
    val badgeIcon = when (item.kind) {
        "metro_station" -> Icons.Filled.DirectionsSubway
        "bus_stop" -> Icons.Filled.DirectionsBus
        else -> Icons.Filled.LocationOn
    }
    val badgeTint = when (item.kind) {
        "metro_station" -> MaterialTheme.colorScheme.primary
        "bus_stop" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }
    val typeLabel = when (item.kind) {
        "metro_station" -> "Metro"
        "bus_stop" -> if (item.roadDir.isNotBlank()) "Bus (${item.roadDir})" else "Bus stop"
        else -> item.category.replaceFirstChar { it.uppercase() }.ifBlank { "Place" }
    }
    val hintText = buildString {
        if (item.matchedGate != null) {
            append("${item.matchedGate.gateName} · ${item.matchedGate.landmark}")
        } else if (item.subtitle.isNotBlank()) {
            append(item.subtitle)
        }
        if (item.kind == "place") {
            val parts = mutableListOf<String>()
            item.nearestMetroStation?.let { nm ->
                val d = nm.distanceM?.let { " (${if (it >= 1000) String.format("%.1f km", it / 1000.0) else "${it}m"})" }.orEmpty()
                parts.add("Metro: ${nm.name}$d")
            }
            item.nearestBusStop?.let { nb ->
                val d = nb.distanceM?.let { " (${if (it >= 1000) String.format("%.1f km", it / 1000.0) else "${it}m"})" }.orEmpty()
                parts.add("Bus: ${nb.name}$d")
            }
            if (parts.isNotEmpty()) {
                if (isNotEmpty()) append("\n")
                append(parts.joinToString(" • "))
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = badgeIcon,
            contentDescription = typeLabel,
            tint = badgeTint,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.kind == "metro_station" && item.lines.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        item.lines.take(3).forEach { ln ->
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(parseMetroColor(ln.colorHex)),
                            )
                        }
                    }
                }
            }
            if (hintText.isNotBlank()) {
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = badgeTint.copy(alpha = 0.12f),
        ) {
            Text(
                text = typeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = badgeTint,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
fun BusStopPickerScreen(
    title: String,
    query: String,
    stopsToShow: List<StopDto>,
    selectedStopId: String?,
    isLoading: Boolean,
    sectionTitle: String,
    emptyText: String,
    isFetchingGps: Boolean = false,
    enableAlphabetIndexWhenBlank: Boolean = true,
    placeSuggestions: List<PlaceSearchItemDto> = emptyList(),
    onSelectPlaceSuggestion: ((PlaceSearchItemDto) -> Unit)? = null,
    onPickOnMap: ((lat: Double, lon: Double, label: String) -> Unit)? = null,
    onQueryChanged: (String) -> Unit,
    onSelectStop: (StopDto) -> Unit,
    onFetchViaGps: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showMapPicker by remember { mutableStateOf(false) }

    if (showMapPicker && onPickOnMap != null) {
        MapPinPickerDialog(
            title = "Pick location on map",
            onConfirm = { lat, lon, label ->
                showMapPicker = false
                onPickOnMap(lat, lon, label)
            },
            onDismiss = { showMapPicker = false },
        )
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    BackHandler(onBack = {
        focusManager.clearFocus()
        onBack()
    })

    val groupedSearch = remember(stopsToShow) { groupOppositeRoadStops(stopsToShow) }
    val alphaSections = remember(groupedSearch, query, enableAlphabetIndexWhenBlank) {
        if (query.isBlank() && enableAlphabetIndexWhenBlank && groupedSearch.size >= 6) {
            buildAlphabeticalSections(groupedSearch) { it.stops.firstOrNull()?.name.orEmpty() }
        } else {
            emptyList()
        }
    }
    val sectionIndexMap = remember(alphaSections) {
        val map = LinkedHashMap<String, Int>()
        var itemIdx = 1 // index 0 is the sectionTitle header
        alphaSections.forEach { sec ->
            map[sec.letter] = itemIdx
            itemIdx += 1 + sec.items.size
        }
        map
    }
    var activeLetter by remember(alphaSections) { mutableStateOf(alphaSections.firstOrNull()?.letter) }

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
                        IconButton(onClick = {
                            focusManager.clearFocus()
                            onBack()
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onPickOnMap != null) {
                            IconButton(onClick = {
                                focusManager.clearFocus()
                                showMapPicker = true
                            }) {
                                Icon(
                                    imageVector = Icons.Filled.Map,
                                    contentDescription = "Pick on map",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        if (onFetchViaGps != null) {
                            IconButton(onClick = {
                                focusManager.clearFocus()
                                onFetchViaGps()
                            }) {
                                if (isFetchingGps) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.MyLocation,
                                        contentDescription = stringResource(R.string.cd_nearest_gps),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChanged,
                    placeholder = { Text("Search stop, area, or landmark…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChanged("") }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_clear_dest))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .focusRequester(focusRequester),
                )
                if (isLoading || isFetchingGps) {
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
            val showPlaceList = query.isNotBlank() && onSelectPlaceSuggestion != null && placeSuggestions.isNotEmpty()
            if (showPlaceList) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 6.dp),
                ) {
                    item(key = "place_hdr_title") {
                        Text(
                            text = "Stops, Metro & Landmarks",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    items(placeSuggestions, key = { "bpl_${it.kind}_${it.stopId}_${it.placeId}_${it.lat}" }) { item ->
                        PlaceSearchItemRow(
                            item = item,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                focusManager.clearFocus()
                                onSelectPlaceSuggestion?.invoke(item)
                            },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            } else if (stopsToShow.isEmpty() && !isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Text(
                        text = emptyText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else if (alphaSections.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "bus_hdr_title") {
                            Text(
                                text = sectionTitle,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        alphaSections.forEach { sec ->
                            item(key = "bus_sec_${sec.letter}") {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = sec.letter,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            items(sec.items, key = { "bus_idx_${sec.letter}_${it.key}" }) { group ->
                                StopGroupCard(
                                    group = group,
                                    selectedStopId = selectedStopId,
                                    onSelectStop = { stop ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        focusManager.clearFocus()
                                        onSelectStop(stop)
                                    },
                                )
                            }
                        }
                    }

                    if (alphaSections.size > 1) {
                        AlphabetIndexRail(
                            letters = alphaSections.map { it.letter },
                            activeLetter = activeLetter,
                            onSelectLetter = { letter ->
                                activeLetter = letter
                                val targetIdx = sectionIndexMap[letter]
                                if (targetIdx != null) {
                                    scope.launch { listState.scrollToItem(targetIdx) }
                                }
                            },
                            modifier = Modifier.padding(end = 4.dp),
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "bus_hdr_plain") {
                        Text(
                            text = sectionTitle,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(groupedSearch, key = { "bus_plain_${it.key}" }) { group ->
                        StopGroupCard(
                            group = group,
                            selectedStopId = selectedStopId,
                            onSelectStop = { stop ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                focusManager.clearFocus()
                                onSelectStop(stop)
                            },
                        )
                    }
                }
            }
        }
    }
}

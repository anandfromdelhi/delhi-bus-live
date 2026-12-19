package com.cityzip.live.ui.metro

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cityzip.live.R
import com.cityzip.live.model.MetroSchematicStationDto
import com.cityzip.live.model.PlaceSearchItemDto
import com.cityzip.live.model.SelectedPlace
import com.cityzip.live.ui.corridor.MetroStationPickerScreen
import com.cityzip.live.ui.corridor.TappableSelectorField
import com.cityzip.live.ui.scanner.OcrScanMode
import com.cityzip.live.ui.scanner.OcrScannerDialog

@Composable
fun MetroJourneyPlannerScreen(
    state: MetroUiState,
    filterStations: (String) -> List<MetroSchematicStationDto>,
    onFromQueryChanged: (String) -> Unit,
    onToQueryChanged: (String) -> Unit,
    onSelectFromStation: (MetroSchematicStationDto) -> Unit,
    onSelectToStation: (MetroSchematicStationDto) -> Unit,
    onSelectFromPlaceItem: (PlaceSearchItemDto) -> Unit = {},
    onSelectToPlaceItem: (PlaceSearchItemDto) -> Unit = {},
    onSelectFromPlace: (SelectedPlace) -> Unit = {},
    onSelectToPlace: (SelectedPlace) -> Unit = {},
    onSetActiveField: (MetroPlannerField?) -> Unit,
    onSwapStations: () -> Unit,
    onFetchNearestGps: () -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    var scanTargetField by remember { mutableStateOf<MetroPlannerField?>(null) }

    if (scanTargetField != null) {
        val target = scanTargetField!!
        val allStations = state.schematic?.stations.orEmpty()
        OcrScannerDialog(
            mode = OcrScanMode.METRO_STATION,
            metroStations = allStations,
            onResultSelected = { scanned ->
                scanTargetField = null
                val exactStation = allStations.firstOrNull { it.name.equals(scanned, ignoreCase = true) }
                when (target) {
                    MetroPlannerField.FROM -> {
                        if (exactStation != null) {
                            onSelectFromStation(exactStation)
                        } else {
                            onFromQueryChanged(scanned)
                            onSetActiveField(MetroPlannerField.FROM)
                        }
                    }
                    MetroPlannerField.TO -> {
                        if (exactStation != null) {
                            onSelectToStation(exactStation)
                        } else {
                            onToQueryChanged(scanned)
                            onSetActiveField(MetroPlannerField.TO)
                        }
                    }
                }
            },
            onDismiss = { scanTargetField = null },
        )
    }

    val activeField = state.activePlannerField
    if (activeField != null) {
        val allStations = state.schematic?.stations.orEmpty()
        val query = if (activeField == MetroPlannerField.FROM) state.fromQuery else state.toQuery
        val filtered = remember(query, allStations) {
            if (query.isBlank()) emptyList() else filterStations(query)
        }
        MetroStationPickerScreen(
            title = stringResource(
                if (activeField == MetroPlannerField.FROM) {
                    R.string.picker_select_start_station
                } else {
                    R.string.picker_select_dest_station
                }
            ),
            query = query,
            allStations = allStations,
            filteredStations = filtered,
            selectedStationId = if (activeField == MetroPlannerField.FROM) {
                state.selectedFromStation?.stopId
            } else {
                state.selectedToStation?.stopId
            },
            isLoadingGps = if (activeField == MetroPlannerField.FROM) state.isFetchingGpsMetro else false,
            placeSuggestions = if (activeField == MetroPlannerField.FROM) state.fromPlaceResults else state.toPlaceResults,
            isSearchingPlaces = state.isSearchingPlaces,
            onSelectPlaceSuggestion = { item ->
                if (activeField == MetroPlannerField.FROM) onSelectFromPlaceItem(item)
                else onSelectToPlaceItem(item)
            },
            onPickOnMap = { lat, lon, label ->
                val place = SelectedPlace(label = label, lat = lat, lon = lon, kind = "map_pin")
                if (activeField == MetroPlannerField.FROM) onSelectFromPlace(place)
                else onSelectToPlace(place)
            },
            onQueryChanged = { q ->
                if (activeField == MetroPlannerField.FROM) onFromQueryChanged(q)
                else onToQueryChanged(q)
            },
            onSelectStation = { st ->
                if (activeField == MetroPlannerField.FROM) onSelectFromStation(st)
                else onSelectToStation(st)
            },
            onFetchNearestGps = if (activeField == MetroPlannerField.FROM) onFetchNearestGps else null,
            onOpenScanner = { scanTargetField = activeField },
            onBack = { onSetActiveField(null) },
        )
        return
    }

    val canSubmit = (state.selectedFromStation != null || state.fromPlace != null || state.fromQuery.isNotBlank()) &&
        (state.selectedToStation != null || state.toPlace != null || state.toQuery.isNotBlank()) &&
        !state.isPlanningJourney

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
                    Text(
                        text = stringResource(R.string.metro_journey_planner_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                if (state.isPlanningJourney || state.isFetchingGpsMetro) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TappableSelectorField(
                            value = state.fromQuery,
                            placeholder = stringResource(R.string.metro_from_hint),
                            leadingIcon = Icons.Filled.DirectionsSubway,
                            leadingTint = MaterialTheme.colorScheme.primary,
                            onClick = { onSetActiveField(MetroPlannerField.FROM) },
                            onClear = if (state.fromQuery.isNotEmpty()) {
                                { onFromQueryChanged("") }
                            } else null,
                            trailingActionIcon = Icons.Filled.DocumentScanner,
                            trailingActionTint = MaterialTheme.colorScheme.primary,
                            trailingActionDesc = stringResource(R.string.cd_scan_metro_sign),
                            onTrailingAction = { scanTargetField = MetroPlannerField.FROM },
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onSwapStations) {
                            Icon(
                                imageVector = Icons.Filled.SwapVert,
                                contentDescription = stringResource(R.string.cd_swap_stops),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                    ) {
                        TextButton(
                            onClick = onFetchNearestGps,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MyLocation,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.metro_nearest_gps),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    TappableSelectorField(
                        value = state.toQuery,
                        placeholder = stringResource(R.string.metro_to_hint),
                        leadingIcon = Icons.Filled.Flag,
                        leadingTint = MaterialTheme.colorScheme.tertiary,
                        onClick = { onSetActiveField(MetroPlannerField.TO) },
                        onClear = if (state.toQuery.isNotEmpty()) {
                            { onToQueryChanged("") }
                        } else null,
                        trailingActionIcon = Icons.Filled.DocumentScanner,
                        trailingActionTint = MaterialTheme.colorScheme.tertiary,
                        trailingActionDesc = stringResource(R.string.cd_scan_metro_sign),
                        onTrailingAction = { scanTargetField = MetroPlannerField.TO },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (state.journeyError != null) {
                        Text(
                            text = state.journeyError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Button(
                        onClick = onSubmit,
                        enabled = canSubmit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        if (state.isPlanningJourney) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.metro_submit_journey),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

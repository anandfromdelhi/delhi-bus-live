package com.cityzip.live.ui.corridor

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cityzip.live.R
import com.cityzip.live.model.PlaceSearchItemDto
import com.cityzip.live.model.SelectedPlace
import com.cityzip.live.model.StopDto
import com.cityzip.live.ui.theme.DeepGreenAccent
import com.cityzip.live.ui.theme.DeepOrchidAccent

@Composable
fun JourneyPlannerScreen(
    state: CorridorUiState,
    onOriginQueryChanged: (String) -> Unit,
    onSelectOriginStop: (StopDto) -> Unit,
    onSelectOriginPlaceItem: (PlaceSearchItemDto) -> Unit = {},
    onSelectOriginPlace: (SelectedPlace) -> Unit = {},
    onDestQueryChanged: (String) -> Unit,
    onSelectDestStop: (StopDto) -> Unit,
    onSelectDestPlaceItem: (PlaceSearchItemDto) -> Unit = {},
    onSelectDestPlace: (SelectedPlace) -> Unit = {},
    onSetActiveSetupField: (SetupField?) -> Unit,
    onFetchViaGps: () -> Unit,
    onStartJourneyWithAlerts: () -> Unit,
    onBack: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val canStart = (state.selectedOriginStop != null || state.selectedOriginPlace != null) &&
        (state.selectedDestStop != null || state.selectedDestPlace != null || state.destQuery.isNotBlank())

    when (state.activeSetupField) {
        SetupField.START,
        SetupField.GPS_NEARBY -> {
            val showGps = state.activeSetupField == SetupField.GPS_NEARBY ||
                (state.originInputQuery.isBlank() && state.originGpsStops.isNotEmpty())
            val stopsToShow = if (state.originInputQuery.isBlank()) {
                state.originGpsStops.ifEmpty { state.frequentOriginOptions }
            } else {
                state.originSearchResults
            }
            val isLoading = if (showGps && state.originInputQuery.isBlank()) {
                state.isFetchingGps
            } else {
                state.isOriginSearching
            }
            val sectionTitle = if (showGps && state.originInputQuery.isBlank()) {
                stringResource(R.string.title_nearest_gps_stops)
            } else {
                stringResource(R.string.title_matching_start_stops)
            }
            val emptyText = stringResource(
                if (state.originInputQuery.isBlank()) R.string.empty_start_no_query
                else R.string.empty_start_no_match
            )
            BusStopPickerScreen(
                title = stringResource(R.string.picker_select_start_stop),
                query = state.originInputQuery,
                stopsToShow = stopsToShow,
                selectedStopId = state.selectedOriginStop?.stopId,
                isLoading = isLoading,
                sectionTitle = sectionTitle,
                emptyText = emptyText,
                isFetchingGps = state.isFetchingGps,
                placeSuggestions = state.originPlaceResults,
                onSelectPlaceSuggestion = { item ->
                    onSelectOriginPlaceItem(item)
                    onSetActiveSetupField(null)
                },
                onPickOnMap = { lat, lon, label ->
                    onSelectOriginPlace(SelectedPlace(label = label, lat = lat, lon = lon, kind = "map_pin"))
                    onSetActiveSetupField(null)
                },
                onQueryChanged = onOriginQueryChanged,
                onSelectStop = { stop ->
                    onSelectOriginStop(stop)
                    onSetActiveSetupField(null)
                },
                onFetchViaGps = onFetchViaGps,
                onBack = { onSetActiveSetupField(null) },
            )
            return
        }

        SetupField.DESTINATION -> {
            val showReachable = state.destQuery.isBlank() && state.selectedOriginStop != null
            val stopsToShow = when {
                state.destQuery.isNotBlank() -> state.destSearchResults
                showReachable -> state.reachableDestStops
                else -> state.frequentDestOptions
            }
            val isLoading = if (showReachable) state.isLoadingReachableDests else state.isDestSearching
            val sectionTitle = if (showReachable) {
                stringResource(R.string.title_reachable_dests, stopsToShow.size)
            } else {
                stringResource(R.string.title_matching_dests)
            }
            val emptyText = stringResource(
                when {
                    state.destQuery.isBlank() && state.selectedOriginStop != null ->
                        R.string.empty_dest_no_reachable
                    state.destQuery.isBlank() -> R.string.empty_dest_type_above
                    else -> R.string.empty_dest_no_match
                }
            )
            BusStopPickerScreen(
                title = stringResource(R.string.picker_select_dest_stop),
                query = state.destQuery,
                stopsToShow = stopsToShow,
                selectedStopId = state.selectedDestStop?.stopId,
                isLoading = isLoading,
                sectionTitle = sectionTitle,
                emptyText = emptyText,
                placeSuggestions = state.destPlaceResults,
                onSelectPlaceSuggestion = { item ->
                    onSelectDestPlaceItem(item)
                    onSetActiveSetupField(null)
                },
                onPickOnMap = { lat, lon, label ->
                    onSelectDestPlace(SelectedPlace(label = label, lat = lat, lon = lon, kind = "map_pin"))
                    onSetActiveSetupField(null)
                },
                onQueryChanged = onDestQueryChanged,
                onSelectStop = { stop ->
                    onSelectDestStop(stop)
                    onSetActiveSetupField(null)
                },
                onBack = { onSetActiveSetupField(null) },
            )
            return
        }

        null -> Unit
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
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                    )
                }
                Text(
                    text = stringResource(R.string.journey_planner_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.journey_planner_sub),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TappableSelectorField(
                            value = state.originInputQuery,
                            placeholder = stringResource(R.string.placeholder_current_stop),
                            leadingIcon = Icons.Filled.DirectionsBus,
                            leadingTint = DeepGreenAccent,
                            onClick = { onSetActiveSetupField(SetupField.START) },
                            onClear = if (state.originInputQuery.isNotEmpty()) {
                                { onOriginQueryChanged("") }
                            } else null,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onFetchViaGps) {
                            if (state.isFetchingGps) {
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

                    TappableSelectorField(
                        value = state.destQuery,
                        placeholder = stringResource(R.string.placeholder_dest_stop),
                        leadingIcon = Icons.Filled.Flag,
                        leadingTint = DeepOrchidAccent,
                        onClick = { onSetActiveSetupField(SetupField.DESTINATION) },
                        onClear = if (state.destQuery.isNotEmpty()) {
                            { onDestQueryChanged("") }
                        } else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            state.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = onStartJourneyWithAlerts,
                enabled = canStart,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.NotificationsActive,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = stringResource(R.string.btn_start_alerts_journey),
                    fontWeight = FontWeight.Bold,
                )
            }

            val quickOriginStops = remember(state.originGpsStops, state.frequentOriginOptions) {
                state.originGpsStops.ifEmpty { state.frequentOriginOptions }
            }
            val groupedQuick = remember(quickOriginStops) { groupOppositeRoadStops(quickOriginStops) }
            if (groupedQuick.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.title_nearest_gps_stops),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(groupedQuick, key = { "jp_quick_${it.key}" }) { group ->
                        StopGroupCard(
                            group = group,
                            selectedStopId = state.selectedOriginStop?.stopId,
                            onSelectStop = { stop ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectOriginStop(stop)
                            },
                        )
                    }
                }
            }
        }
    }
}

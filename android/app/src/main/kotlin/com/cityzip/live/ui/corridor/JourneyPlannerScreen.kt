package com.cityzip.live.ui.corridor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cityzip.live.R
import com.cityzip.live.model.StopDto
import com.cityzip.live.ui.theme.DeepGreenAccent
import com.cityzip.live.ui.theme.DeepOrchidAccent

@Composable
fun JourneyPlannerScreen(
    state: CorridorUiState,
    onOriginQueryChanged: (String) -> Unit,
    onSelectOriginStop: (StopDto) -> Unit,
    onDestQueryChanged: (String) -> Unit,
    onSelectDestStop: (StopDto) -> Unit,
    onSetActiveSetupField: (SetupField?) -> Unit,
    onFetchViaGps: () -> Unit,
    onStartJourneyWithAlerts: () -> Unit,
    onBack: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val canStart = state.selectedOriginStop != null &&
        (state.selectedDestStop != null || state.destQuery.isNotBlank())

    BackHandler(enabled = state.activeSetupField != null) {
        focusManager.clearFocus()
        onSetActiveSetupField(null)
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
                        OutlinedTextField(
                            value = state.originInputQuery,
                            onValueChange = onOriginQueryChanged,
                            placeholder = { Text(stringResource(R.string.placeholder_current_stop)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.DirectionsBus,
                                    contentDescription = null,
                                    tint = DeepGreenAccent,
                                )
                            },
                            trailingIcon = {
                                if (state.originInputQuery.isNotEmpty()) {
                                    IconButton(onClick = { onOriginQueryChanged("") }) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = stringResource(R.string.cd_clear_start),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { if (it.isFocused) onSetActiveSetupField(SetupField.START) },
                        )
                        IconButton(onClick = {
                            focusManager.clearFocus()
                            onFetchViaGps()
                        }) {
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

                    OutlinedTextField(
                        value = state.destQuery,
                        onValueChange = onDestQueryChanged,
                        placeholder = { Text(stringResource(R.string.placeholder_dest_stop)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Flag,
                                contentDescription = null,
                                tint = DeepOrchidAccent,
                            )
                        },
                        trailingIcon = {
                            if (state.destQuery.isNotEmpty()) {
                                IconButton(onClick = { onDestQueryChanged("") }) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.cd_clear_dest),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) onSetActiveSetupField(SetupField.DESTINATION) },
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
                onClick = {
                    focusManager.clearFocus()
                    onStartJourneyWithAlerts()
                },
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

            val isOriginActive = state.activeSetupField == SetupField.START ||
                state.activeSetupField == SetupField.GPS_NEARBY ||
                (state.activeSetupField == null && state.selectedOriginStop == null)

            if (isOriginActive) {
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
                val title = if (showGps && state.originInputQuery.isBlank()) {
                    stringResource(R.string.title_nearest_gps_stops)
                } else {
                    stringResource(R.string.title_matching_start_stops)
                }
                val emptyText = stringResource(
                    if (state.originInputQuery.isBlank()) R.string.empty_start_no_query
                    else R.string.empty_start_no_match
                )
                JourneyGroupedStopsSection(
                    keyPrefix = "jp_start",
                    title = title,
                    stops = stopsToShow,
                    selectedStopId = state.selectedOriginStop?.stopId,
                    isLoading = isLoading,
                    emptyText = emptyText,
                    showDoneButton = state.activeSetupField != null,
                    onDone = {
                        focusManager.clearFocus()
                        onSetActiveSetupField(null)
                    },
                    onSelectStop = { stop ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectOriginStop(stop)
                        onSetActiveSetupField(SetupField.DESTINATION)
                    },
                )
            } else {
                val showReachable = state.destQuery.isBlank() && state.selectedOriginStop != null
                val stopsToShow = when {
                    state.destQuery.isNotBlank() -> state.destSearchResults
                    showReachable -> state.reachableDestStops
                    else -> state.frequentDestOptions
                }
                val isLoading = if (showReachable) state.isLoadingReachableDests else state.isDestSearching
                val title = if (showReachable) {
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
                JourneyGroupedStopsSection(
                    keyPrefix = "jp_dest",
                    title = title,
                    stops = stopsToShow,
                    selectedStopId = state.selectedDestStop?.stopId,
                    isLoading = isLoading,
                    emptyText = emptyText,
                    showDoneButton = state.activeSetupField != null,
                    onDone = {
                        focusManager.clearFocus()
                        onSetActiveSetupField(null)
                    },
                    onSelectStop = { stop ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        focusManager.clearFocus()
                        onSelectDestStop(stop)
                        onSetActiveSetupField(null)
                    },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.JourneyGroupedStopsSection(
    keyPrefix: String,
    title: String,
    stops: List<StopDto>,
    selectedStopId: String?,
    isLoading: Boolean,
    emptyText: String,
    showDoneButton: Boolean,
    onDone: () -> Unit,
    onSelectStop: (StopDto) -> Unit,
) {
    val grouped = remember(stops) { groupOppositeRoadStops(stops) }

    if (isLoading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (showDoneButton) {
            TextButton(onClick = onDone) {
                Text(stringResource(R.string.btn_done))
            }
        }
    }
    if (stops.isEmpty() && !isLoading) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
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
    } else {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(grouped, key = { "${keyPrefix}_${it.key}" }) { group ->
                StopGroupCard(
                    group = group,
                    selectedStopId = selectedStopId,
                    onSelectStop = onSelectStop,
                )
            }
        }
    }
}

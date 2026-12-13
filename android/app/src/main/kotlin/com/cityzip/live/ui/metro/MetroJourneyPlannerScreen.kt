package com.cityzip.live.ui.metro

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsSubway
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cityzip.live.R
import com.cityzip.live.model.MetroSchematicStationDto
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
    onSetActiveField: (MetroPlannerField?) -> Unit,
    onSwapStations: () -> Unit,
    onFetchNearestGps: () -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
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

    BackHandler(enabled = state.activePlannerField != null) {
        focusManager.clearFocus()
        onSetActiveField(null)
    }

    val activeQuery = when (state.activePlannerField) {
        MetroPlannerField.FROM -> state.fromQuery
        MetroPlannerField.TO -> state.toQuery
        null -> ""
    }
    val suggestions = remember(activeQuery, state.activePlannerField, state.schematic) {
        if (state.activePlannerField != null) filterStations(activeQuery) else emptyList()
    }
    val canSubmit = (state.selectedFromStation != null || state.fromQuery.isNotBlank()) &&
        (state.selectedToStation != null || state.toQuery.isNotBlank()) &&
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
                        OutlinedTextField(
                            value = state.fromQuery,
                            onValueChange = onFromQueryChanged,
                            label = { Text(stringResource(R.string.metro_from_hint)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.DirectionsSubway,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (state.fromQuery.isNotEmpty()) {
                                        IconButton(onClick = { onFromQueryChanged("") }) {
                                            Icon(Icons.Filled.Close, contentDescription = null)
                                        }
                                    }
                                    IconButton(onClick = { scanTargetField = MetroPlannerField.FROM }) {
                                        Icon(
                                            imageVector = Icons.Filled.DocumentScanner,
                                            contentDescription = stringResource(R.string.cd_scan_metro_sign),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { if (it.isFocused) onSetActiveField(MetroPlannerField.FROM) },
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

                    OutlinedTextField(
                        value = state.toQuery,
                        onValueChange = onToQueryChanged,
                        label = { Text(stringResource(R.string.metro_to_hint)) },
                        leadingIcon = {
                            Icon(
                                Icons.Filled.Flag,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (state.toQuery.isNotEmpty()) {
                                    IconButton(onClick = { onToQueryChanged("") }) {
                                        Icon(Icons.Filled.Close, contentDescription = null)
                                    }
                                }
                                IconButton(onClick = { scanTargetField = MetroPlannerField.TO }) {
                                    Icon(
                                        imageVector = Icons.Filled.DocumentScanner,
                                        contentDescription = stringResource(R.string.cd_scan_metro_sign),
                                        tint = MaterialTheme.colorScheme.tertiary,
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) onSetActiveField(MetroPlannerField.TO) },
                    )

                    if (state.journeyError != null) {
                        Text(
                            text = state.journeyError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            onSubmit()
                        },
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

            // Autocomplete Station Picker List
            if (suggestions.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    LazyColumn(
                        contentPadding = PaddingValues(vertical = 6.dp),
                    ) {
                        items(suggestions, key = { it.stopId }) { st ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (state.activePlannerField == MetroPlannerField.FROM) {
                                            onSelectFromStation(st)
                                        } else {
                                            focusManager.clearFocus()
                                            onSelectToStation(st)
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    st.lines.forEach { ln ->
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
                                        text = st.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = st.lines.joinToString(" • ") { it.name },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (st.isInterchange) {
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
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
    }
}

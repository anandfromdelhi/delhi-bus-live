package com.cityzip.live.ui.corridor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.cityzip.live.R
import com.cityzip.live.model.RouteStopDetailDto
import com.cityzip.live.model.ScheduledBusAlertDto
import com.cityzip.live.ui.theme.Celadon
import com.cityzip.live.ui.theme.DeepGreenAccent
import com.cityzip.live.ui.theme.DeepInk
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScheduleBusAlertScreen(
    state: CorridorUiState,
    onFlipDirection: () -> Unit,
    onSaveAlert: (
        routeId: String,
        stopId: String,
        scheduleMode: String,
        windowStartMin: Int,
        windowEndMin: Int,
        stopsBefore: Int,
        stopAfterFirst: Boolean,
    ) -> Unit,
    onToggleAlert: (Long, Boolean) -> Unit,
    onDeleteAlert: (Long) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val details = state.scheduleAlertDraftRouteDetails
    val stops = details?.stops.orEmpty()

    var selectedStop by remember(details?.routeId, state.scheduleAlertDraftPreselectedStopId, stops.size) {
        mutableStateOf<RouteStopDetailDto?>(
            stops.firstOrNull { it.stopId == state.scheduleAlertDraftPreselectedStopId }
                ?: stops.firstOrNull { it.isOriginStop }
                ?: stops.firstOrNull()
        )
    }
    var scheduleMode by remember { mutableStateOf("TOMORROW") }
    var startMinute by remember { mutableIntStateOf(8 * 60) } // 8:00 AM default
    var durationMin by remember { mutableIntStateOf(60) } // max 1 hr
    var stopsBefore by remember { mutableIntStateOf(2) }
    var stopAfterFirst by remember { mutableStateOf(false) }

    var showStopPicker by remember { mutableStateOf(false) }
    var stopFilterQuery by remember { mutableStateOf("") }
    var showTimePicker by remember { mutableStateOf(false) }

    val prefs = remember(context) {
        context.getSharedPreferences("cityzip_prefs", Context.MODE_PRIVATE)
    }
    var showIntroPrompt by remember {
        mutableStateOf(!prefs.getBoolean("has_seen_bus_alert_intro", false))
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val activeCount = state.scheduledAlerts.count { it.isActive }
    val limitReached = activeCount >= state.scheduledAlertsMaxActive
    val endMinute = (startMinute + durationMin).coerceAtMost(23 * 60 + 59)

    if (showIntroPrompt) {
        AlertDialog(
            onDismissRequest = {
                prefs.edit().putBoolean("has_seen_bus_alert_intro", true).apply()
                showIntroPrompt = false
            },
            icon = {
                Icon(
                    imageVector = Icons.Filled.NotificationsActive,
                    contentDescription = null,
                    tint = DeepGreenAccent,
                )
            },
            title = {
                Text(
                    text = "How Bus Tomorrow Alerts Work",
                    fontWeight = FontWeight.ExtraBold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Never miss your morning or daily bus—even when the app is closed:",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "• Pick your bus route & boarding stop.\n" +
                            "• Choose Tomorrow, Weekdays, or Every Day and set a 1-hour window.\n" +
                            "• Choose how many stops ahead to get an alarm-style push notification.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        prefs.edit().putBoolean("has_seen_bus_alert_intro", true).apply()
                        showIntroPrompt = false
                    },
                ) {
                    Text("Got it")
                }
            },
        )
    }

    if (showTimePicker) {
        val tpState = rememberTimePickerState(
            initialHour = (startMinute / 60).coerceIn(0, 23),
            initialMinute = (startMinute % 60).coerceIn(0, 59),
            is24Hour = false,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(stringResource(R.string.sched_start_time)) },
            text = { TimePicker(state = tpState) },
            confirmButton = {
                Button(
                    onClick = {
                        startMinute = (tpState.hour * 60 + tpState.minute).coerceIn(0, 23 * 60 + 44)
                        showTimePicker = false
                    }
                ) {
                    Text(stringResource(R.string.btn_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
        )
    }

    if (showStopPicker) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val filteredStops = remember(stops, stopFilterQuery) {
            val q = stopFilterQuery.trim().lowercase()
            if (q.isBlank()) stops else stops.filter { it.name.lowercase().contains(q) }
        }
        ModalBottomSheet(
            onDismissRequest = { showStopPicker = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.sched_select_stop),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                )
                OutlinedTextField(
                    value = stopFilterQuery,
                    onValueChange = { stopFilterQuery = it },
                    placeholder = { Text(stringResource(R.string.hint_search_new_last_stop)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                ) {
                    items(filteredStops, key = { "${it.sequence}_${it.stopId}" }) { st ->
                        val isSel = st.stopId == selectedStop?.stopId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedStop = st
                                    showStopPicker = false
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${st.sequence}. ${st.name}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.Medium,
                                color = if (isSel) DeepGreenAccent else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${st.distanceFromStartKm} km",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }
                        Text(
                            text = stringResource(R.string.sched_alert_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { showIntroPrompt = true }) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = "How it works",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (limitReached) MaterialTheme.colorScheme.errorContainer else Celadon,
                        ) {
                            Text(
                                text = "$activeCount / ${state.scheduledAlertsMaxActive}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (limitReached) MaterialTheme.colorScheme.onErrorContainer else DeepInk,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                if (state.isLoadingScheduledAlerts || state.isSavingScheduledAlert) {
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (details != null) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(shape = RoundedCornerShape(10.dp), color = Celadon) {
                                    Text(
                                        text = details.routeNumber,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = DeepInk,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${details.firstStopName} → ${details.lastStopName}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (!details.reverseRouteId.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = onFlipDirection,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.route_flip_dir),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Stop Selector
            item {
                Text(
                    text = stringResource(R.string.sched_select_stop),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Surface(
                    onClick = { if (stops.isNotEmpty()) showStopPicker = true },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Filled.Place, contentDescription = null, tint = DeepGreenAccent)
                        Text(
                            text = selectedStop?.let { "${it.sequence}. ${it.name}" }
                                ?: stringResource(R.string.sched_select_stop),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Days Selector
            item {
                Text(
                    text = stringResource(R.string.sched_days_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "TOMORROW" to stringResource(R.string.sched_mode_tomorrow),
                        "WEEKDAYS" to stringResource(R.string.sched_mode_weekdays),
                        "ALL_WEEK" to stringResource(R.string.sched_mode_all_week),
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = scheduleMode == mode,
                            onClick = { scheduleMode = mode },
                            label = { Text(label) },
                        )
                    }
                }
            }

            // Time Window (max 1 hr)
            item {
                Text(
                    text = stringResource(R.string.sched_window_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(onClick = { showTimePicker = true }) {
                        Icon(Icons.Filled.AccessTime, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${formatMinutesAmPm(startMinute)} – ${formatMinutesAmPm(endMinute)}")
                    }
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15 to "15m", 30 to "30m", 45 to "45m", 60 to "1 hr").forEach { (dur, label) ->
                        FilterChip(
                            selected = durationMin == dur,
                            onClick = { durationMin = dur },
                            label = { Text(label) },
                        )
                    }
                }
            }

            // Stops Before
            item {
                Text(
                    text = stringResource(R.string.sched_stops_before_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..5).forEach { count ->
                        FilterChip(
                            selected = stopsBefore == count,
                            onClick = { stopsBefore = count },
                            label = { Text("$count") },
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.sched_stops_before_fmt, stopsBefore),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Repeat Mode
            item {
                Text(
                    text = stringResource(R.string.sched_repeat_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !stopAfterFirst,
                        onClick = { stopAfterFirst = false },
                        label = { Text(stringResource(R.string.sched_repeat_every_bus)) },
                    )
                    FilterChip(
                        selected = stopAfterFirst,
                        onClick = { stopAfterFirst = true },
                        label = { Text(stringResource(R.string.sched_stop_after_first)) },
                    )
                }
            }

            if (!state.scheduledAlertError.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = state.scheduledAlertError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            if (!state.scheduledAlertSuccess.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Celadon,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = state.scheduledAlertSuccess,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = DeepInk,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            item {
                if (limitReached) {
                    Text(
                        text = stringResource(R.string.sched_limit_reached, state.scheduledAlertsMaxActive),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Button(
                    onClick = {
                        val rid = details?.routeId ?: return@Button
                        val sid = selectedStop?.stopId ?: return@Button
                        onSaveAlert(
                            rid,
                            sid,
                            scheduleMode,
                            startMinute,
                            endMinute,
                            stopsBefore,
                            stopAfterFirst,
                        )
                    },
                    enabled = details != null && selectedStop != null && !limitReached && !state.isSavingScheduledAlert,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DeepGreenAccent,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    if (state.isSavingScheduledAlert) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.sched_save_btn),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }

            // Saved Alerts List
            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = stringResource(R.string.sched_saved_list_title, activeCount, state.scheduledAlertsMaxActive),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                )
            }

            if (state.scheduledAlerts.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.sched_empty_list),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.scheduledAlerts, key = { it.id }) { alert ->
                    SavedScheduledAlertRow(
                        alert = alert,
                        onToggle = { onToggleAlert(alert.id, it) },
                        onDelete = { onDeleteAlert(alert.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedScheduledAlertRow(
    alert: ScheduledBusAlertDto,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val modeLabel = when (alert.scheduleMode) {
        "WEEKDAYS" -> stringResource(R.string.sched_mode_weekdays)
        "ALL_WEEK" -> stringResource(R.string.sched_mode_all_week)
        else -> stringResource(R.string.sched_mode_tomorrow)
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Filled.DirectionsBus, contentDescription = null, tint = DeepGreenAccent)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Route ${alert.routeNumber} • ${alert.stopName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$modeLabel • ${formatMinutesAmPm(alert.windowStartMin)} – ${formatMinutesAmPm(alert.windowEndMin)} • ${alert.stopsBefore} stops early",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = alert.isActive,
                onCheckedChange = onToggle,
            )
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

private fun formatMinutesAmPm(totalMin: Int): String {
    val clamped = totalMin.coerceIn(0, 1439)
    val h24 = clamped / 60
    val m = clamped % 60
    val amPm = if (h24 < 12) "AM" else "PM"
    val h12 = when {
        h24 == 0 -> 12
        h24 > 12 -> h24 - 12
        else -> h24
    }
    return String.format(Locale.US, "%d:%02d %s", h12, m, amPm)
}

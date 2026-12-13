package com.cityzip.live.ui.journey

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cityzip.live.R
import com.cityzip.live.notifications.FloatingBubbleBridge
import com.cityzip.live.notifications.FloatingJourneyBubbleService

@Composable
fun FloatingBubbleToggleChip(
    onPreferenceChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isBubbleRunning by FloatingBubbleBridge.isRunning.collectAsStateWithLifecycle()
    var showOverlayDialog by remember { mutableStateOf(false) }

    if (showOverlayDialog) {
        AlertDialog(
            onDismissRequest = { showOverlayDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.BubbleChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = { Text(stringResource(R.string.dialog_overlay_perm_title)) },
            text = { Text(stringResource(R.string.dialog_overlay_perm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showOverlayDialog = false
                        onPreferenceChanged(true)
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}"),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                ) {
                    Text(stringResource(R.string.btn_allow_overlay_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showOverlayDialog = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
        )
    }

    Surface(
        onClick = {
            if (isBubbleRunning) {
                FloatingJourneyBubbleService.stop(context)
                onPreferenceChanged(false)
            } else if (Settings.canDrawOverlays(context)) {
                FloatingJourneyBubbleService.startIfAllowed(context)
                onPreferenceChanged(true)
            } else {
                showOverlayDialog = true
            }
        },
        shape = RoundedCornerShape(10.dp),
        color = if (isBubbleRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (isBubbleRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.BubbleChart,
                contentDescription = null,
                tint = if (isBubbleRunning) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(R.string.bubble_toggle_label),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (isBubbleRunning) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

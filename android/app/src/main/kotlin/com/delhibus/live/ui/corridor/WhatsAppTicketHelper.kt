package com.delhibus.live.ui.corridor

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.delhibus.live.MainActivity
import com.delhibus.live.R
import com.delhibus.live.telemetry.TelemetryManager
import com.delhibus.live.ui.theme.DeepGreenAccent
import com.delhibus.live.ui.theme.DeepInk
import com.delhibus.live.ui.theme.DeepOrchidAccent
import com.delhibus.live.ui.theme.SoftCyan

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

internal const val DTC_WHATSAPP_NUMBER_DIGITS = "918744073223"
internal const val DTC_WHATSAPP_NUMBER_DISPLAY = "+91 8744073223"
private const val TICKET_HELPER_CHANNEL_ID = "ticket_helper"
private const val TICKET_HELPER_NOTIF_ID = 4102

@Immutable
data class TicketTripInfo(
    val routeNumber: String? = null,
    val isAc: Boolean? = null,
    val originName: String = "",
    val destinationName: String = "",
)

internal fun buildWhatsAppTicketUrl(initialMessage: String = "Hi"): String {
    val encoded = URLEncoder.encode(initialMessage, StandardCharsets.UTF_8.name()).replace("+", "%20")
    return "https://wa.me/$DTC_WHATSAPP_NUMBER_DIGITS?text=$encoded"
}

internal fun formatTicketRouteBadge(info: TicketTripInfo, context: Context? = null): String? {
    val route = info.routeNumber?.trim()?.takeIf { it.isNotBlank() }
    val acText = when (info.isAc) {
        true -> context?.getString(R.string.ac_label) ?: "AC"
        false -> context?.getString(R.string.non_ac_label) ?: "Non-AC"
        null -> null
    }
    return when {
        route != null && acText != null -> context?.getString(R.string.ticket_route_ac_fmt, route, acText) ?: "Route $route • $acText"
        route != null -> context?.getString(R.string.ticket_route_fmt, route) ?: "Route $route"
        acText != null -> acText
        else -> null
    }
}

internal fun formatTicketHelperSummary(info: TicketTripInfo, context: Context? = null): String {
    val prefix = formatTicketRouteBadge(info, context)
    val origin = info.originName.trim().ifBlank { context?.getString(R.string.ticket_your_stop) ?: "Your stop" }
    val dest = info.destinationName.trim().ifBlank { context?.getString(R.string.label_destination) ?: "Destination" }
    return if (prefix != null) {
        "$prefix • $origin → $dest"
    } else {
        "$origin → $dest"
    }
}

internal fun copyDestinationToClipboard(context: Context, info: TicketTripInfo): String? {
    val textToCopy = info.destinationName.trim().ifBlank { info.originName.trim() }
    if (textToCopy.isBlank()) return null
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return null
    clipboard.setPrimaryClip(ClipData.newPlainText("DTC Stop", textToCopy))
    return textToCopy
}

private fun postSilentTicketHelperNotification(context: Context, info: TicketTripInfo) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return
    }

    val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (mgr.getNotificationChannel(TICKET_HELPER_CHANNEL_ID) == null) {
        val channel = NotificationChannel(
            TICKET_HELPER_CHANNEL_ID,
            context.getString(R.string.ticket_notif_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.ticket_notif_channel_desc)
            setShowBadge(false)
        }
        mgr.createNotificationChannel(channel)
    }

    val returnIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val pendingIntent = PendingIntent.getActivity(
        context,
        TICKET_HELPER_NOTIF_ID,
        returnIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val summary = formatTicketHelperSummary(info, context)
    val notif = NotificationCompat.Builder(context, TICKET_HELPER_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_bus)
        .setContentTitle(context.getString(R.string.ticket_notif_title))
        .setContentText(summary)
        .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
        .setContentIntent(pendingIntent)
        .setAutoCancel(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build()

    runCatching {
        NotificationManagerCompat.from(context).notify(TICKET_HELPER_NOTIF_ID, notif)
    }
}

internal fun launchDtcWhatsAppTicketFlow(context: Context, info: TicketTripInfo): Boolean {
    val copied = copyDestinationToClipboard(context, info)
    if (copied != null) {
        Toast.makeText(context, context.getString(R.string.ticket_copied_toast, copied), Toast.LENGTH_SHORT).show()
    }
    postSilentTicketHelperNotification(context, info)

    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(buildWhatsAppTicketUrl()))
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

@Composable
fun WhatsAppTicketHelperDialog(
    tripInfo: TicketTripInfo,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var launchFailed by remember { mutableStateOf(false) }
    val routeBadge = remember(tripInfo, context) { formatTicketRouteBadge(tripInfo, context) }
    val fromName = tripInfo.originName.trim().ifBlank { stringResource(R.string.ticket_your_current_stop) }
    val toName = tripInfo.destinationName.trim().ifBlank { stringResource(R.string.ticket_your_dest) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SoftCyan.copy(alpha = 0.55f),
            ) {
                Icon(
                    imageVector = Icons.Filled.ConfirmationNumber,
                    contentDescription = null,
                    tint = DeepGreenAccent,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(24.dp),
                )
            }
        },
        title = {
            Text(
                text = stringResource(R.string.ticket_dialog_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (routeBadge != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = SoftCyan,
                            ) {
                                Text(
                                    text = routeBadge,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = DeepInk,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DirectionsBus,
                                contentDescription = null,
                                tint = DeepGreenAccent,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = stringResource(R.string.ticket_from_fmt, fromName),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Flag,
                                contentDescription = null,
                                tint = DeepOrchidAccent,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = stringResource(R.string.ticket_to_fmt, toName),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.ticket_dialog_info, DTC_WHATSAPP_NUMBER_DISPLAY),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (launchFailed) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.ticket_launch_failed, DTC_WHATSAPP_NUMBER_DISPLAY),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            OutlinedButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(
                                        ClipData.newPlainText("DTC WhatsApp", DTC_WHATSAPP_NUMBER_DISPLAY)
                                    )
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.ticket_copied_number, DTC_WHATSAPP_NUMBER_DISPLAY),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.btn_copy_number), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val opened = launchDtcWhatsAppTicketFlow(context, tripInfo)
                    TelemetryManager.trackEvent(
                        "whatsapp_ticket_tap",
                        mapOf("opened" to opened.toString(), "route" to tripInfo.routeNumber.orEmpty()),
                    )
                    if (opened) {
                        onDismiss()
                    } else {
                        launchFailed = true
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = DeepGreenAccent,
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.ConfirmationNumber,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.btn_open_whatsapp), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_cancel))
            }
        },
    )
}

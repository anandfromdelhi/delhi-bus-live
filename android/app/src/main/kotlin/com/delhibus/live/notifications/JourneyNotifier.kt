package com.delhibus.live.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.delhibus.live.MainActivity
import com.delhibus.live.R
import java.util.Locale
import kotlin.math.roundToInt

object JourneyNotifier {
    const val ONGOING_NOTIFICATION_ID = 4101
    private const val STOP_ALERT_NOTIFICATION_ID = 4102
    private const val DEST_TWO_STOPS_NOTIFICATION_ID = 4103
    private const val DEST_ALERT_NOTIFICATION_ID = 4104

    private const val CHANNEL_ONGOING = "journey_ongoing_v1"
    private const val CHANNEL_STOP_2MIN = "journey_stop_2min_v1"
    private const val CHANNEL_STOP_SILENT = "journey_stop_silent_v1"
    private const val CHANNEL_DEST_1STOP = "journey_dest_1stop_v1"
    private const val CHANNEL_DEST_SILENT = "journey_dest_silent_v1"

    fun ensureChannels(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (mgr.getNotificationChannel(CHANNEL_ONGOING) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ONGOING,
                    "Active Bus Journey",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Shows live bus stop progress while you are on a journey"
                    setShowBadge(false)
                }
            )
        }

        if (mgr.getNotificationChannel(CHANNEL_STOP_2MIN) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_STOP_2MIN,
                    "Upcoming Bus Stop Alerts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Alerts before reaching each bus stop"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 320L)
                }
            )
        }

        if (mgr.getNotificationChannel(CHANNEL_STOP_SILENT) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_STOP_SILENT,
                    "Upcoming Bus Stop (Silent)",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Silent progress notifications before each bus stop"
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }

        if (mgr.getNotificationChannel(CHANNEL_DEST_1STOP) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_DEST_1STOP,
                    "Destination Approaching Alerts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Alert at the last 2 stops before your destination"
                    enableLights(true)
                    lightColor = Color.GREEN
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 320L, 140L, 320L, 140L, 480L)
                }
            )
        }

        if (mgr.getNotificationChannel(CHANNEL_DEST_SILENT) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_DEST_SILENT,
                    "Destination Approaching (Silent)",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Silent notification at the last 2 stops before your destination"
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
    }

    fun buildOngoingNotification(
        context: Context,
        routeNumber: String,
        currentStopName: String,
        nextStopName: String,
        stopsLeft: Int,
        minutesLeft: Int,
        distanceLeftM: Double,
        isPositionLost: Boolean,
    ): Notification {
        ensureChannels(context)
        val openAppIntent = PendingIntent.getActivity(
            context,
            100,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val endIntent = PendingIntent.getService(
            context,
            101,
            Intent(context, JourneyTrackingService::class.java).apply {
                action = JourneyTrackingService.ACTION_END_JOURNEY
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (isPositionLost) {
            "Route $routeNumber • Waiting for GPS"
        } else {
            "Route $routeNumber • Next: $nextStopName"
        }
        val body = if (isPositionLost) {
            "Near $currentStopName • $stopsLeft stops left"
        } else {
            "$stopsLeft stops left • ~$minutesLeft min • ${formatDistance(distanceLeftM)}"
        }

        return NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "End Journey", endIntent)
            .build()
    }

    fun showStopApproachingAlert(
        context: Context,
        event: JourneyAlertEvent.StopApproachingTwoMin,
        silent: Boolean = false,
    ) {
        ensureChannels(context)
        if (!silent) vibrateSingle(context)
        if (!canPostNotifications(context)) return

        val distText = formatDistance(event.distanceLeftToDestM)
        val title = "Approaching: ${event.nextStopName} (~2 min)"
        val shortText = "Current: ${event.currentStopName} • ${event.stopsLeftToDestination} stops left"
        val expandedText = "Current stop: ${event.currentStopName}\n" +
            "Next stop: ${event.nextStopName}\n" +
            "${event.stopsLeftToDestination} stops left to destination • ~${event.minutesLeftToDest} min ($distText)"

        val channelId = if (silent) CHANNEL_STOP_SILENT else CHANNEL_STOP_2MIN
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(shortText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedText))
            .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setSilent(silent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context)
            .notify(STOP_ALERT_NOTIFICATION_ID + event.stopIndex, notif)
    }

    fun showTwoStopsBeforeDestinationAlert(
        context: Context,
        event: JourneyAlertEvent.TwoStopsBeforeDestination,
        silent: Boolean = false,
    ) {
        ensureChannels(context)
        if (!silent) vibrateSingle(context)
        if (!canPostNotifications(context)) return

        val distText = formatDistance(event.distanceLeftM)
        val title = "2 stops before ${event.destinationName}"
        val body = "Next: ${event.nextStopName} • ~${event.minutesLeft} min left ($distText)"

        val channelId = if (silent) CHANNEL_DEST_SILENT else CHANNEL_DEST_1STOP
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setSilent(silent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(DEST_TWO_STOPS_NOTIFICATION_ID, notif)
    }

    fun showDestinationImminentAlert(
        context: Context,
        event: JourneyAlertEvent.OneStopBeforeDestination,
        silent: Boolean = false,
    ) {
        ensureChannels(context)
        if (!silent) vibrateMultiple(context)
        if (!canPostNotifications(context)) return

        val distText = formatDistance(event.distanceLeftM)
        val title = "Next stop is your destination!"
        val body = "${event.destinationName} • ~${event.minutesLeft} min left ($distText)"

        val channelId = if (silent) CHANNEL_DEST_SILENT else CHANNEL_DEST_1STOP
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setSilent(silent)
            .setAutoCancel(true)
        if (!silent) {
            builder.setCategory(NotificationCompat.CATEGORY_ALARM)
                .setLights(Color.GREEN, 500, 500)
        }
        val notif = builder.build().apply {
            if (!silent) {
                flags = flags or Notification.FLAG_SHOW_LIGHTS
            }
        }

        NotificationManagerCompat.from(context).notify(DEST_ALERT_NOTIFICATION_ID, notif)
    }

    fun cancelAllJourneyNotifications(context: Context) {
        NotificationManagerCompat.from(context).cancel(ONGOING_NOTIFICATION_ID)
        NotificationManagerCompat.from(context).cancel(DEST_TWO_STOPS_NOTIFICATION_ID)
        NotificationManagerCompat.from(context).cancel(DEST_ALERT_NOTIFICATION_ID)
    }

    fun formatDistance(meters: Double): String {
        val safeM = meters.coerceAtLeast(0.0)
        return if (safeM < 1000.0) {
            "${safeM.roundToInt()} m"
        } else {
            String.format(Locale.US, "%.1f km", safeM / 1000.0)
        }
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun vibrateSingle(context: Context) {
        vibrateEffect(
            context,
            VibrationEffect.createOneShot(320L, VibrationEffect.DEFAULT_AMPLITUDE),
        )
    }

    private fun vibrateMultiple(context: Context) {
        vibrateEffect(
            context,
            VibrationEffect.createWaveform(longArrayOf(0L, 320L, 140L, 320L, 140L, 480L), -1),
        )
    }

    private fun vibrateEffect(context: Context, effect: VibrationEffect) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(effect)
            }
        }
    }
}

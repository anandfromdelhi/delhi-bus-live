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
    private const val DEST_ALERT_NOTIFICATION_ID = 4103

    private const val CHANNEL_ONGOING = "journey_ongoing_v1"
    private const val CHANNEL_STOP_2MIN = "journey_stop_2min_v1"
    private const val CHANNEL_DEST_1STOP = "journey_dest_1stop_v1"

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
                    "Upcoming Bus Stop (2 min)",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Pops up 2 minutes before reaching each bus stop"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 320L)
                }
            )
        }

        if (mgr.getNotificationChannel(CHANNEL_DEST_1STOP) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_DEST_1STOP,
                    "Destination Next Stop Alert",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Flashing alert 1 stop before your destination"
                    enableLights(true)
                    lightColor = Color.GREEN
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 320L, 140L, 320L, 140L, 480L)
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
    ) {
        ensureChannels(context)
        vibrateSingle(context)
        if (!canPostNotifications(context)) return

        val distText = formatDistance(event.distanceLeftToDestM)
        val title = "Approaching: ${event.nextStopName} (~2 min)"
        val shortText = "Current: ${event.currentStopName} • ${event.stopsLeftToDestination} stops left"
        val expandedText = "Current stop: ${event.currentStopName}\n" +
            "Next stop: ${event.nextStopName}\n" +
            "${event.stopsLeftToDestination} stops left to destination • ~${event.minutesLeftToDest} min ($distText)"

        val notif = NotificationCompat.Builder(context, CHANNEL_STOP_2MIN)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(shortText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context)
            .notify(STOP_ALERT_NOTIFICATION_ID + event.stopIndex, notif)
    }

    fun showDestinationImminentAlert(
        context: Context,
        event: JourneyAlertEvent.OneStopBeforeDestination,
    ) {
        ensureChannels(context)
        vibrateMultiple(context)
        if (!canPostNotifications(context)) return

        val distText = formatDistance(event.distanceLeftM)
        val title = "Next stop is your destination!"
        val body = "${event.destinationName} • ~${event.minutesLeft} min left ($distText)"

        val notif = NotificationCompat.Builder(context, CHANNEL_DEST_1STOP)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setLights(Color.GREEN, 500, 500)
            .setAutoCancel(true)
            .build()
            .apply {
                flags = flags or Notification.FLAG_SHOW_LIGHTS
            }

        NotificationManagerCompat.from(context).notify(DEST_ALERT_NOTIFICATION_ID, notif)
    }

    fun cancelAllJourneyNotifications(context: Context) {
        NotificationManagerCompat.from(context).cancel(ONGOING_NOTIFICATION_ID)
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

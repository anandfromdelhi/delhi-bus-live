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
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationAttributes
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
    const val EXTRA_OPEN_JOURNEY = "extra_open_journey"
    const val ONGOING_NOTIFICATION_ID = 4101
    private const val STOP_ALERT_NOTIFICATION_ID = 4102
    private const val DEST_TWO_STOPS_NOTIFICATION_ID = 4103
    private const val DEST_ALERT_NOTIFICATION_ID = 4104
    private const val DEST_THREE_STOPS_NOTIFICATION_ID = 4105
    private const val CUSTOM_STOP_ALERT_NOTIFICATION_ID = 4106

    private const val CHANNEL_ONGOING = "journey_ongoing_v1"
    private const val CHANNEL_STOP_2MIN = "journey_stop_2min_v1"
    private const val CHANNEL_STOP_SILENT = "journey_stop_silent_v1"
    private const val CHANNEL_DEST_WAKEUP = "journey_dest_wakeup_v2"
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

        if (mgr.getNotificationChannel(CHANNEL_DEST_WAKEUP) == null) {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_DEST_WAKEUP,
                    "Destination Wake-Up Alerts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Sound & vibration alert just before 3rd last and 2nd last stops (works when locked)"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    enableLights(true)
                    lightColor = Color.GREEN
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 420L, 160L, 420L, 160L, 520L)
                    setSound(soundUri, audioAttrs)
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
                putExtra(EXTRA_OPEN_JOURNEY, true)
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

    fun showThreeStopsBeforeDestinationAlert(
        context: Context,
        event: JourneyAlertEvent.ThreeStopsBeforeDestination,
        silent: Boolean = false,
    ) {
        val distText = formatDistance(event.distanceLeftM)
        showDestinationWakeupNotification(
            context = context,
            notificationId = DEST_THREE_STOPS_NOTIFICATION_ID,
            title = "3rd last stop next: ${event.thirdLastStopName}",
            body = "Approaching 3rd last stop before ${event.destinationName} • ~${event.minutesLeft} min ($distText)",
            silent = silent,
            strongVibration = false,
        )
    }

    fun showTwoStopsBeforeDestinationAlert(
        context: Context,
        event: JourneyAlertEvent.TwoStopsBeforeDestination,
        silent: Boolean = false,
    ) {
        val distText = formatDistance(event.distanceLeftM)
        showDestinationWakeupNotification(
            context = context,
            notificationId = DEST_TWO_STOPS_NOTIFICATION_ID,
            title = "2nd last stop next: ${event.nextStopName}",
            body = "Get ready before ${event.destinationName} • ~${event.minutesLeft} min left ($distText)",
            silent = silent,
            strongVibration = true,
        )
    }

    fun showDestinationImminentAlert(
        context: Context,
        event: JourneyAlertEvent.OneStopBeforeDestination,
        silent: Boolean = false,
    ) {
        val distText = formatDistance(event.distanceLeftM)
        showDestinationWakeupNotification(
            context = context,
            notificationId = DEST_ALERT_NOTIFICATION_ID,
            title = "Next stop is your destination!",
            body = "${event.destinationName} • ~${event.minutesLeft} min left ($distText)",
            silent = silent,
            strongVibration = true,
        )
    }

    fun showCustomStopApproachingAlert(
        context: Context,
        event: JourneyAlertEvent.CustomStopApproaching,
    ) {
        val distText = formatDistance(event.distanceLeftM)
        showDestinationWakeupNotification(
            context = context,
            notificationId = CUSTOM_STOP_ALERT_NOTIFICATION_ID + event.stopIndex,
            title = "Approaching stop alert: ${event.stopName}",
            body = "~${event.minutesLeft} min left ($distText)",
            silent = false,
            strongVibration = true,
        )
    }

    private fun showDestinationWakeupNotification(
        context: Context,
        notificationId: Int,
        title: String,
        body: String,
        silent: Boolean,
        strongVibration: Boolean,
    ) {
        ensureChannels(context)
        if (!silent) {
            if (strongVibration) vibrateMultiple(context, alarmUsage = true)
            else vibrateSingle(context, alarmUsage = true)
        }
        if (!canPostNotifications(context)) return

        val openAppIntent = PendingIntent.getActivity(
            context,
            100,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_JOURNEY, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val channelId = if (silent) CHANNEL_DEST_SILENT else CHANNEL_DEST_WAKEUP
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent)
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

        NotificationManagerCompat.from(context).notify(notificationId, notif)
    }

    fun cancelAllJourneyNotifications(context: Context) {
        NotificationManagerCompat.from(context).cancel(ONGOING_NOTIFICATION_ID)
        NotificationManagerCompat.from(context).cancel(DEST_THREE_STOPS_NOTIFICATION_ID)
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

    internal fun vibrateWakeup(context: Context, strong: Boolean) {
        if (strong) {
            vibrateMultiple(context, alarmUsage = true)
        } else {
            vibrateSingle(context, alarmUsage = true)
        }
    }

    private fun vibrateSingle(context: Context, alarmUsage: Boolean = false) {
        vibrateEffect(
            context,
            VibrationEffect.createOneShot(420L, VibrationEffect.DEFAULT_AMPLITUDE),
            alarmUsage = alarmUsage,
        )
    }

    private fun vibrateMultiple(context: Context, alarmUsage: Boolean = false) {
        vibrateEffect(
            context,
            VibrationEffect.createWaveform(longArrayOf(0L, 420L, 160L, 420L, 160L, 520L), -1),
            alarmUsage = alarmUsage,
        )
    }

    private fun vibrateEffect(
        context: Context,
        effect: VibrationEffect,
        alarmUsage: Boolean = false,
    ) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (alarmUsage && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vibrator.vibrate(effect, attrs)
            } else if (alarmUsage) {
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, audioAttrs)
            } else {
                vibrator.vibrate(effect)
            }
        }
    }
}

package com.cityzip.live.notifications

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
import com.cityzip.live.MainActivity
import com.cityzip.live.R
import com.cityzip.live.localizedFor
import com.cityzip.live.localizedFormatDistance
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
    private const val INTERCHANGE_ALERT_NOTIFICATION_ID = 4107
    private const val ARRIVAL_CONFIRM_NOTIFICATION_ID = 4108

    private const val CHANNEL_ONGOING = "journey_ongoing_v1"
    private const val CHANNEL_STOP_2MIN = "journey_stop_2min_v1"
    private const val CHANNEL_STOP_SILENT = "journey_stop_silent_v1"
    private const val CHANNEL_DEST_WAKEUP = "journey_dest_wakeup_v2"
    private const val CHANNEL_DEST_SILENT = "journey_dest_silent_v1"

    fun ensureChannels(context: Context) {
        val lCtx = context.localizedFor()
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (mgr.getNotificationChannel(CHANNEL_ONGOING) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ONGOING,
                    lCtx.getString(R.string.notif_channel_ongoing_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = lCtx.getString(R.string.notif_channel_ongoing_desc)
                    setShowBadge(false)
                }
            )
        }

        if (mgr.getNotificationChannel(CHANNEL_STOP_2MIN) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_STOP_2MIN,
                    lCtx.getString(R.string.notif_channel_stop_2min_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = lCtx.getString(R.string.notif_channel_stop_2min_desc)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 320L)
                }
            )
        }

        if (mgr.getNotificationChannel(CHANNEL_STOP_SILENT) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_STOP_SILENT,
                    lCtx.getString(R.string.notif_channel_stop_silent_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = lCtx.getString(R.string.notif_channel_stop_silent_desc)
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
                    lCtx.getString(R.string.notif_channel_dest_wakeup_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = lCtx.getString(R.string.notif_channel_dest_wakeup_desc)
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
                    lCtx.getString(R.string.notif_channel_dest_silent_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = lCtx.getString(R.string.notif_channel_dest_silent_desc)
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
        doorSide: String? = null,
    ): Notification {
        val lCtx = context.localizedFor()
        ensureChannels(lCtx)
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
            lCtx.getString(R.string.notif_journey_waiting_gps, routeNumber)
        } else {
            lCtx.getString(R.string.notif_journey_next_stop, routeNumber, nextStopName)
        }
        val doorSuffix = doorSideSuffix(lCtx, doorSide)
        val body = if (isPositionLost) {
            lCtx.getString(R.string.notif_journey_lost_body, currentStopName, stopsLeft)
        } else {
            val base = lCtx.getString(
                R.string.notif_journey_progress_body,
                stopsLeft,
                minutesLeft,
                localizedFormatDistance(lCtx, distanceLeftM),
            )
            if (doorSuffix.isNotEmpty()) "$base • $doorSuffix" else base
        }

        return NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, lCtx.getString(R.string.btn_end_journey), endIntent)
            .build()
    }

    fun showStopApproachingAlert(
        context: Context,
        event: JourneyAlertEvent.StopApproachingTwoMin,
        silent: Boolean = false,
    ) {
        val lCtx = context.localizedFor()
        ensureChannels(lCtx)
        if (!silent) vibrateSingle(context)
        if (!canPostNotifications(context)) return

        val distText = localizedFormatDistance(lCtx, event.distanceLeftToDestM)
        val title = lCtx.getString(R.string.notif_approaching_stop_title, event.nextStopName)
        val doorSuffix = doorSideSuffix(lCtx, event.doorSide)
        val baseBody = lCtx.getString(
            R.string.notif_approaching_stop_body,
            event.stopsLeftToDestination,
            event.minutesLeftToDest,
            distText,
        )
        val body = if (doorSuffix.isNotEmpty()) "$baseBody • $doorSuffix" else baseBody

        val channelId = if (silent) CHANNEL_STOP_SILENT else CHANNEL_STOP_2MIN
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setSilent(silent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context)
            .notify(STOP_ALERT_NOTIFICATION_ID + event.stopIndex, notif)
    }

    fun showInterchangeApproachingAlert(
        context: Context,
        event: JourneyAlertEvent.InterchangeApproaching,
        silent: Boolean = false,
    ) {
        val lCtx = context.localizedFor()
        val title = lCtx.getString(R.string.notif_interchange_title, event.stationName)
        val baseBody = if (event.isWalkTransfer) {
            lCtx.getString(
                R.string.notif_interchange_walk_body,
                event.nextLineName,
                event.stopsLeftToDestination,
                event.minutesLeftToDest,
            )
        } else {
            lCtx.getString(
                R.string.notif_interchange_body,
                event.nextLineName,
                event.stopsLeftToDestination,
                event.minutesLeftToDest,
            )
        }
        val doorSuffix = doorSideSuffix(lCtx, event.doorSide)
        val body = if (doorSuffix.isNotEmpty()) "$baseBody • $doorSuffix" else baseBody
        showDestinationWakeupNotification(
            context = lCtx,
            notificationId = INTERCHANGE_ALERT_NOTIFICATION_ID + event.stopIndex,
            title = title,
            body = body,
            silent = silent,
            strongVibration = true,
        )
    }

    fun showThreeStopsBeforeDestinationAlert(
        context: Context,
        event: JourneyAlertEvent.ThreeStopsBeforeDestination,
        silent: Boolean = false,
    ) {
        val lCtx = context.localizedFor()
        val distText = localizedFormatDistance(lCtx, event.distanceLeftM)
        showDestinationWakeupNotification(
            context = lCtx,
            notificationId = DEST_THREE_STOPS_NOTIFICATION_ID,
            title = lCtx.getString(R.string.notif_three_stops_title),
            body = lCtx.getString(
                R.string.notif_three_stops_body,
                event.thirdLastStopName,
                event.destinationName,
                event.minutesLeft,
                distText,
            ),
            silent = silent,
            strongVibration = false,
        )
    }

    fun showTwoStopsBeforeDestinationAlert(
        context: Context,
        event: JourneyAlertEvent.TwoStopsBeforeDestination,
        silent: Boolean = false,
    ) {
        val lCtx = context.localizedFor()
        val distText = localizedFormatDistance(lCtx, event.distanceLeftM)
        showDestinationWakeupNotification(
            context = lCtx,
            notificationId = DEST_TWO_STOPS_NOTIFICATION_ID,
            title = lCtx.getString(R.string.notif_two_stops_title),
            body = lCtx.getString(
                R.string.notif_two_stops_body,
                event.destinationName,
                event.minutesLeft,
                distText,
            ),
            silent = silent,
            strongVibration = true,
        )
    }

    fun showDestinationImminentAlert(
        context: Context,
        event: JourneyAlertEvent.OneStopBeforeDestination,
        silent: Boolean = false,
    ) {
        val lCtx = context.localizedFor()
        val distText = localizedFormatDistance(lCtx, event.distanceLeftM)
        val doorSuffix = doorSideSuffix(lCtx, event.doorSide)
        val baseBody = lCtx.getString(
            R.string.notif_one_stop_body,
            event.destinationName,
            event.minutesLeft,
            distText,
        )
        showDestinationWakeupNotification(
            context = lCtx,
            notificationId = DEST_ALERT_NOTIFICATION_ID,
            title = lCtx.getString(R.string.notif_one_stop_title),
            body = if (doorSuffix.isNotEmpty()) "$baseBody • $doorSuffix" else baseBody,
            silent = silent,
            strongVibration = true,
        )
    }

    private fun doorSideSuffix(context: Context, doorSide: String?): String {
        return when {
            doorSide.equals("LEFT", ignoreCase = true) -> context.getString(R.string.notif_doors_left_suffix)
            doorSide.equals("RIGHT", ignoreCase = true) -> context.getString(R.string.notif_doors_right_suffix)
            else -> ""
        }
    }

    fun showCustomStopApproachingAlert(
        context: Context,
        event: JourneyAlertEvent.CustomStopApproaching,
    ) {
        val lCtx = context.localizedFor()
        val distText = localizedFormatDistance(lCtx, event.distanceLeftM)
        showDestinationWakeupNotification(
            context = lCtx,
            notificationId = CUSTOM_STOP_ALERT_NOTIFICATION_ID + event.stopIndex,
            title = lCtx.getString(R.string.notif_custom_stop_title, event.stopName),
            body = lCtx.getString(
                R.string.notif_custom_stop_body,
                event.minutesLeft,
                distText,
            ),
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

    fun showArrivalConfirmNotification(
        context: Context,
        destinationName: String,
    ) {
        val lCtx = context.localizedFor()
        ensureChannels(lCtx)
        vibrateMultiple(context, alarmUsage = true)
        if (!canPostNotifications(context)) return

        val openAppIntent = PendingIntent.getActivity(
            context,
            102,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_JOURNEY, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val confirmIntent = PendingIntent.getService(
            context,
            103,
            Intent(context, JourneyTrackingService::class.java).apply {
                action = JourneyTrackingService.ACTION_CONFIRM_ARRIVAL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_DEST_WAKEUP)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(lCtx.getString(R.string.notif_arrived_confirm_title, destinationName))
            .setContentText(lCtx.getString(R.string.notif_arrived_confirm_body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(lCtx.getString(R.string.notif_arrived_confirm_body)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(openAppIntent)
            .addAction(0, lCtx.getString(R.string.btn_confirm_arrival_end), confirmIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(ARRIVAL_CONFIRM_NOTIFICATION_ID, notif)
    }

    fun cancelAllJourneyNotifications(context: Context) {
        val mgr = NotificationManagerCompat.from(context)
        mgr.cancel(ONGOING_NOTIFICATION_ID)
        mgr.cancel(DEST_THREE_STOPS_NOTIFICATION_ID)
        mgr.cancel(DEST_TWO_STOPS_NOTIFICATION_ID)
        mgr.cancel(DEST_ALERT_NOTIFICATION_ID)
        mgr.cancel(ARRIVAL_CONFIRM_NOTIFICATION_ID)
        for (i in 0 until 60) {
            mgr.cancel(STOP_ALERT_NOTIFICATION_ID + i)
            mgr.cancel(INTERCHANGE_ALERT_NOTIFICATION_ID + i)
        }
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

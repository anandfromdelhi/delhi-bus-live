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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.cityzip.live.MainActivity
import com.cityzip.live.R
import com.cityzip.live.localizedFor

object BusAlarmNotifier {
    const val WATCH_ONGOING_NOTIFICATION_ID = 4201
    private const val CHANNEL_WATCH_ONGOING = "bus_watch_ongoing_v1"
    private const val CHANNEL_ID = "bus_arrivals_wakeup_v2"
    private const val CHANNEL_SCHEDULED_ALARM = "scheduled_bus_alarm_v1"
    const val EXTRA_ALERT_ROUTE_ID = "extra_alert_route_id"
    const val EXTRA_ALERT_VEHICLE_ID = "extra_alert_vehicle_id"
    const val EXTRA_ALERT_STOP_ID = "extra_alert_stop_id"

    fun ensureChannel(context: Context) {
        val lCtx = context.localizedFor()
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mgr.getNotificationChannel(CHANNEL_WATCH_ONGOING) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_WATCH_ONGOING,
                    lCtx.getString(R.string.notif_watch_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = lCtx.getString(R.string.notif_watch_channel_desc)
                    setShowBadge(false)
                }
            )
        }
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val channel = NotificationChannel(
                CHANNEL_ID,
                lCtx.getString(R.string.notif_wakeup_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = lCtx.getString(R.string.notif_wakeup_channel_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                enableLights(true)
                lightColor = Color.GREEN
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 420L, 160L, 420L, 160L, 520L)
                setSound(soundUri, audioAttrs)
            }
            mgr.createNotificationChannel(channel)
        }
        if (mgr.getNotificationChannel(CHANNEL_SCHEDULED_ALARM) == null) {
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val schedChannel = NotificationChannel(
                CHANNEL_SCHEDULED_ALARM,
                lCtx.getString(R.string.notif_scheduled_alarm_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = lCtx.getString(R.string.notif_scheduled_alarm_channel_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                enableLights(true)
                lightColor = Color.GREEN
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 500L, 180L, 500L, 180L, 650L)
                setSound(alarmUri, audioAttrs)
            }
            mgr.createNotificationChannel(schedChannel)
        }
    }

    fun buildWatchingNotification(
        context: Context,
        routeNumber: String,
        vehicleId: String,
        targetStopName: String,
        statusText: String,
    ): Notification {
        val lCtx = context.localizedFor()
        ensureChannel(lCtx)
        val openAppIntent = PendingIntent.getActivity(
            context,
            200,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            context,
            201,
            Intent(context, BusArrivalWatchService::class.java).apply {
                action = BusArrivalWatchService.ACTION_STOP_WATCH
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_WATCH_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(lCtx.getString(R.string.notif_watch_title, routeNumber, vehicleId))
            .setContentText(statusText.ifBlank { lCtx.getString(R.string.notif_watch_default_body, targetStopName) })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, lCtx.getString(R.string.notif_stop_alert_action), stopIntent)
            .build()
    }

    fun triggerArrivalAlert(context: Context, title: String, body: String) {
        ensureChannel(context)
        JourneyNotifier.vibrateWakeup(context, strong = true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val openAppIntent = PendingIntent.getActivity(
            context,
            202,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setLights(Color.GREEN, 500, 500)
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(title.hashCode(), notif)
    }

    fun triggerScheduledBusAlarm(
        context: Context,
        alertId: Long,
        routeNumber: String,
        stopName: String,
        stopsAway: Int,
        etaMinutes: Int,
        nearStopName: String,
        routeId: String = "",
        vehicleId: String = "",
        stopId: String = "",
    ) {
        val lCtx = context.localizedFor()
        ensureChannel(lCtx)
        JourneyNotifier.vibrateWakeup(lCtx, strong = true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                lCtx,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notifId = 5000 + (alertId % 1000).toInt()
        val openAppIntent = PendingIntent.getActivity(
            lCtx,
            notifId,
            Intent(lCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (routeId.isNotBlank()) {
                    putExtra(EXTRA_ALERT_ROUTE_ID, routeId)
                    putExtra(EXTRA_ALERT_VEHICLE_ID, vehicleId)
                    putExtra(EXTRA_ALERT_STOP_ID, stopId)
                }
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozeIntent = PendingIntent.getBroadcast(
            lCtx,
            notifId + 1000,
            Intent(lCtx, ScheduledAlertActionReceiver::class.java).apply {
                action = ScheduledAlertActionReceiver.ACTION_SNOOZE_NEXT
                putExtra(ScheduledAlertActionReceiver.EXTRA_ALERT_ID, alertId)
                putExtra(ScheduledAlertActionReceiver.EXTRA_NOTIF_ID, notifId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopTodayIntent = PendingIntent.getBroadcast(
            lCtx,
            notifId + 2000,
            Intent(lCtx, ScheduledAlertActionReceiver::class.java).apply {
                action = ScheduledAlertActionReceiver.ACTION_STOP_TODAY
                putExtra(ScheduledAlertActionReceiver.EXTRA_ALERT_ID, alertId)
                putExtra(ScheduledAlertActionReceiver.EXTRA_NOTIF_ID, notifId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (stopsAway <= 0) {
            lCtx.getString(R.string.sched_notif_arriving_title, routeNumber, stopName)
        } else {
            lCtx.getString(R.string.sched_notif_away_title, routeNumber, stopsAway, stopName)
        }
        val nearPart = if (nearStopName.isNotBlank()) {
            lCtx.getString(R.string.sched_notif_near_body, nearStopName, etaMinutes)
        } else {
            lCtx.getString(R.string.sched_notif_eta_body, etaMinutes)
        }

        val notif = NotificationCompat.Builder(lCtx, CHANNEL_SCHEDULED_ALARM)
            .setSmallIcon(R.drawable.ic_stat_bus)
            .setContentTitle(title)
            .setContentText(nearPart)
            .setStyle(NotificationCompat.BigTextStyle().bigText(nearPart))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setLights(Color.GREEN, 500, 500)
            .setContentIntent(openAppIntent)
            .addAction(0, lCtx.getString(R.string.sched_action_snooze_next), snoozeIntent)
            .addAction(0, lCtx.getString(R.string.sched_action_stop_today), stopTodayIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(lCtx).notify(notifId, notif)
    }
}

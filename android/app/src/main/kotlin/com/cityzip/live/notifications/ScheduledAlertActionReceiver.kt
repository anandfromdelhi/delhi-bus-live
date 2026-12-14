package com.cityzip.live.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.cityzip.live.network.CityZipApiClient
import com.cityzip.live.telemetry.TelemetryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ScheduledAlertActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alertId = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
        if (notifId >= 0) {
            NotificationManagerCompat.from(context).cancel(notifId)
        }
        if (alertId <= 0L) return

        when (intent.action) {
            ACTION_SNOOZE_NEXT -> {
                // Server already logged the current vehicle_id; next approaching bus in window will ring.
            }
            ACTION_STOP_TODAY -> {
                val pending = goAsync()
                val appCtx = context.applicationContext
                TelemetryManager.init(appCtx)
                val userId = TelemetryManager.installIdOrNull().orEmpty()
                val serverUrl = PushTokenRegistrar.resolveServerUrl(appCtx)
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        runCatching {
                            CityZipApiClient().dismissBusAlertToday(serverUrl, alertId, userId)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_SNOOZE_NEXT = "com.cityzip.live.action.SCHED_SNOOZE_NEXT"
        const val ACTION_STOP_TODAY = "com.cityzip.live.action.SCHED_STOP_TODAY"
        const val EXTRA_ALERT_ID = "extra_alert_id"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
    }
}

package com.cityzip.live.notifications

import com.cityzip.live.telemetry.TelemetryManager
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class CityZipMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        TelemetryManager.init(applicationContext)
        val userId = TelemetryManager.installIdOrNull() ?: return
        if (token.isNotBlank()) {
            PushTokenRegistrar.uploadTokenAsync(
                userId = userId,
                token = token,
                serverUrl = PushTokenRegistrar.resolveServerUrl(applicationContext),
            )
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        if (data["type"] != "scheduled_bus_alert") return

        val alertId = data["alert_id"]?.toLongOrNull() ?: return
        val routeNumber = data["route_number"].orEmpty().ifBlank { "Bus" }
        val stopName = data["stop_name"].orEmpty().ifBlank { "your stop" }
        val stopsAway = data["stops_away"]?.toIntOrNull() ?: 1
        val etaMinutes = data["eta_minutes"]?.toIntOrNull() ?: 1
        val nearStopName = data["near_stop_name"].orEmpty()
        val routeId = data["route_id"].orEmpty()
        val vehicleId = data["vehicle_id"].orEmpty()
        val stopId = data["stop_id"].orEmpty()

        BusAlarmNotifier.triggerScheduledBusAlarm(
            context = applicationContext,
            alertId = alertId,
            routeNumber = routeNumber,
            stopName = stopName,
            stopsAway = stopsAway,
            etaMinutes = etaMinutes,
            nearStopName = nearStopName,
            routeId = routeId,
            vehicleId = vehicleId,
            stopId = stopId,
        )
    }
}

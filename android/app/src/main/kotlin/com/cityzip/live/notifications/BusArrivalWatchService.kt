package com.cityzip.live.notifications

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.cityzip.live.R
import com.cityzip.live.localizedFor
import com.cityzip.live.model.ApproachingBusDto
import com.cityzip.live.model.BusDetailsResponse
import com.cityzip.live.model.WatchedBusAlarm
import com.cityzip.live.network.CityZipApiClient
import com.cityzip.live.ui.corridor.DEFAULT_SERVER_URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class BusArrivalAlarmEvaluation(
    val shouldTrigger: Boolean,
    val stopsAway: Int?,
    val nearStopName: String,
    val etaMinutes: Int?,
    val distanceKm: Double?,
)

/**
 * Evaluates a `/api/bus-details` snapshot to detect when the watched bus is
 * 1 stop earlier (or arriving) relative to the user's origin stop.
 */
internal fun evaluateBusDetailsForAlarm(
    details: BusDetailsResponse,
    useExpectedLocation: Boolean,
    leadStops: Int = 1,
): BusArrivalAlarmEvaluation {
    val vehicle = details.vehicle
        ?: return BusArrivalAlarmEvaluation(
            shouldTrigger = false,
            stopsAway = null,
            nearStopName = "",
            etaMinutes = null,
            distanceKm = null,
        )

    val effectiveSeq = if (useExpectedLocation) {
        vehicle.expectedCurrentStopSequence ?: vehicle.currentStopSequence
    } else {
        vehicle.currentStopSequence
    }

    val stops = details.stops
    val busIdx = if (effectiveSeq != null) {
        stops.indexOfFirst { it.sequence == effectiveSeq }
    } else {
        stops.indexOfFirst { it.isCurrentStop }
    }
    val origIdx = stops.indexOfFirst { it.isOriginStop }
    val stopsAway = if (busIdx >= 0 && origIdx >= busIdx) origIdx - busIdx else null
    val alreadyPassedOrigin = busIdx >= 0 && origIdx >= 0 && busIdx > origIdx

    val distKm = if (useExpectedLocation) {
        vehicle.expectedDistanceToOriginKm ?: vehicle.distanceToOriginKm
    } else {
        vehicle.distanceToOriginKm
    }
    val etaMin = if (useExpectedLocation) {
        vehicle.expectedEtaMinutes ?: vehicle.etaMinutes
    } else {
        vehicle.etaMinutes
    }
    val nearStop = if (useExpectedLocation) {
        vehicle.expectedCurrentStopName.ifBlank { vehicle.currentStopName }
    } else {
        vehicle.currentStopName
    }

    val clampedLead = leadStops.coerceIn(1, 3)
    val shouldTrigger = when {
        alreadyPassedOrigin -> false
        stopsAway != null -> stopsAway <= clampedLead
        else -> (distKm != null && distKm <= (0.45 * clampedLead)) || (etaMin != null && etaMin <= (2 * clampedLead))
    }

    return BusArrivalAlarmEvaluation(
        shouldTrigger = shouldTrigger,
        stopsAway = stopsAway,
        nearStopName = nearStop,
        etaMinutes = etaMin,
        distanceKm = distKm,
    )
}

internal fun evaluateCorridorBusForAlarm(
    bus: ApproachingBusDto,
    useExpectedLocation: Boolean,
    leadStops: Int = 1,
): BusArrivalAlarmEvaluation {
    val clampedLead = leadStops.coerceIn(1, 3)
    val distKm = if (useExpectedLocation) bus.expectedDistanceKm ?: bus.distanceKm else bus.distanceKm
    val etaMin = if (useExpectedLocation) bus.expectedEtaMinutes ?: bus.etaMinutes else bus.etaMinutes
    val nearStop = if (useExpectedLocation) {
        bus.expectedNearStop.ifBlank { bus.nearStop }
    } else {
        bus.nearStop
    }
    return BusArrivalAlarmEvaluation(
        shouldTrigger = distKm <= (0.45 * clampedLead) || etaMin <= (2 * clampedLead),
        stopsAway = null,
        nearStopName = nearStop,
        etaMinutes = etaMin,
        distanceKm = distKm,
    )
}

internal data class BusWatchConfig(
    val alarm: WatchedBusAlarm,
    val originStopId: String?,
    val serverUrl: String = DEFAULT_SERVER_URL,
    val useExpectedLocation: Boolean = true,
)

/** In-process state bridge between [BusArrivalWatchService] and [CorridorViewModel]. */
object BusWatchBridge {
    private val _config = MutableStateFlow<BusWatchConfig?>(null)
    internal val config: StateFlow<BusWatchConfig?> = _config.asStateFlow()

    private val _alarmState = MutableStateFlow<WatchedBusAlarm?>(null)
    val alarmState: StateFlow<WatchedBusAlarm?> = _alarmState.asStateFlow()

    internal fun startWatching(
        alarm: WatchedBusAlarm,
        originStopId: String?,
        serverUrl: String,
        useExpectedLocation: Boolean,
    ) {
        val cfg = BusWatchConfig(
            alarm = alarm,
            originStopId = originStopId,
            serverUrl = serverUrl,
            useExpectedLocation = useExpectedLocation,
        )
        _config.value = cfg
        _alarmState.value = alarm
    }

    internal fun markTriggered(vehicleId: String) {
        val cur = _alarmState.value ?: return
        if (cur.vehicleId != vehicleId) return
        val updated = cur.copy(triggered = true)
        _alarmState.value = updated
        _config.value = _config.value?.copy(alarm = updated)
    }

    internal fun clear() {
        _config.value = null
        _alarmState.value = null
    }
}

class BusArrivalWatchService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val api = CityZipApiClient()
    private var watchJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeVehicleId: String? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_WATCH) {
            BusWatchBridge.clear()
            stopWatchingAndFinish()
            return START_NOT_STICKY
        }

        val cfg = BusWatchBridge.config.value
        if (cfg == null || cfg.alarm.triggered) {
            stopSelf()
            return START_NOT_STICKY
        }

        val lCtx = localizedFor()
        BusAlarmNotifier.ensureChannel(lCtx)
        val initialNotif = BusAlarmNotifier.buildWatchingNotification(
            context = lCtx,
            routeNumber = cfg.alarm.routeNumber,
            vehicleId = cfg.alarm.vehicleId,
            targetStopName = cfg.alarm.targetStopName,
            statusText = lCtx.getString(R.string.watch_status_init, cfg.alarm.targetStopName),
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                BusAlarmNotifier.WATCH_ONGOING_NOTIFICATION_ID,
                initialNotif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(BusAlarmNotifier.WATCH_ONGOING_NOTIFICATION_ID, initialNotif)
        }

        if (activeVehicleId != cfg.alarm.vehicleId || watchJob?.isActive != true) {
            activeVehicleId = cfg.alarm.vehicleId
            startWatchLoop()
        }
        return START_STICKY
    }

    private fun startWatchLoop() {
        watchJob?.cancel()
        acquireWakeLock()

        watchJob = serviceScope.launch {
            while (isActive) {
                val cfg = BusWatchBridge.config.value
                if (cfg == null || cfg.alarm.triggered) {
                    stopWatchingAndFinish()
                    break
                }

                runCatching {
                    val details = api.getBusDetails(
                        baseUrl = cfg.serverUrl,
                        routeId = cfg.alarm.routeId,
                        vehicleId = cfg.alarm.vehicleId,
                        originStopId = cfg.originStopId,
                        destQuery = null,
                    )
                    val eval = evaluateBusDetailsForAlarm(details, cfg.useExpectedLocation, cfg.alarm.leadStops)
                    val lCtx = applicationContext.localizedFor()
                    if (eval.shouldTrigger) {
                        val stopHint = eval.nearStopName.ifBlank { cfg.alarm.targetStopName }
                        val etaHint = eval.etaMinutes?.let { lCtx.getString(R.string.watch_eta_suffix, it) }.orEmpty()
                        val stopsPrefix = when (eval.stopsAway) {
                            0 -> lCtx.getString(R.string.watch_arriving_at, cfg.alarm.targetStopName)
                            1 -> lCtx.getString(R.string.watch_one_stop_away, cfg.alarm.targetStopName)
                            else -> lCtx.getString(R.string.watch_approaching, cfg.alarm.targetStopName)
                        }
                        BusAlarmNotifier.triggerArrivalAlert(
                            context = lCtx,
                            title = lCtx.getString(R.string.watch_alert_title, cfg.alarm.routeNumber, stopsPrefix),
                            body = lCtx.getString(R.string.watch_alert_body, cfg.alarm.vehicleId, stopHint, etaHint),
                        )
                        BusWatchBridge.markTriggered(cfg.alarm.vehicleId)
                        stopWatchingAndFinish()
                        return@launch
                    } else {
                        val statusText = buildString {
                            if (eval.stopsAway != null) {
                                append(lCtx.getString(R.string.watch_stops_away, eval.stopsAway))
                            } else {
                                append(lCtx.getString(R.string.watch_tracking_live))
                            }
                            eval.etaMinutes?.let { append(lCtx.getString(R.string.watch_eta_suffix, it)) }
                            if (eval.nearStopName.isNotBlank()) {
                                append(lCtx.getString(R.string.road_near_stop, eval.nearStopName))
                            }
                        }
                        val notif = BusAlarmNotifier.buildWatchingNotification(
                            context = lCtx,
                            routeNumber = cfg.alarm.routeNumber,
                            vehicleId = cfg.alarm.vehicleId,
                            targetStopName = cfg.alarm.targetStopName,
                            statusText = statusText,
                        )
                        NotificationManagerCompat.from(applicationContext)
                            .notify(BusAlarmNotifier.WATCH_ONGOING_NOTIFICATION_ID, notif)
                    }
                }

                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val lock = wakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "CityZip:BusArrivalWatchWakeLock",
            ).apply {
                setReferenceCounted(false)
            }
            wakeLock = lock
            if (!lock.isHeld) {
                lock.acquire(2L * 60L * 60L * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
        }
    }

    private fun stopWatchingAndFinish() {
        watchJob?.cancel()
        releaseWakeLock()
        NotificationManagerCompat.from(applicationContext)
            .cancel(BusAlarmNotifier.WATCH_ONGOING_NOTIFICATION_ID)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        watchJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP_WATCH = "com.cityzip.live.action.STOP_BUS_WATCH"
        private const val POLL_INTERVAL_MS = 8_000L
    }
}

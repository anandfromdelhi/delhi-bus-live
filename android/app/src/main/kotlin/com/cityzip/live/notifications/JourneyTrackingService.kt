package com.cityzip.live.notifications

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.cityzip.live.location.CellStoreStats
import com.cityzip.live.location.CellTowerRecord
import com.cityzip.live.location.CellTowerScanner
import com.cityzip.live.location.CellTowerStore
import com.cityzip.live.location.JourneyEstimateSnapshot
import com.cityzip.live.location.JourneyPositionEstimator
import com.cityzip.live.location.LocationHelper
import com.cityzip.live.model.JourneyAlertMode
import com.cityzip.live.model.JourneyRouteOptionDto
import com.cityzip.live.model.JourneyStopDto
import com.cityzip.live.model.JourneySummaryData
import com.cityzip.live.network.CityZipApiClient
import com.cityzip.live.telemetry.TelemetryManager
import com.cityzip.live.ui.corridor.DEFAULT_SERVER_URL
import java.io.File
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ActiveJourneySession(
    val route: JourneyRouteOptionDto,
    val originName: String,
    val destinationName: String,
    val serverUrl: String = DEFAULT_SERVER_URL,
    val startedAtMs: Long,
    val routeRevision: Int = 0,
    val preserveProgressOnUpdate: Boolean = false,
    val estimate: JourneyEstimateSnapshot = JourneyEstimateSnapshot(),
    val isOneStopDestinationBannerActive: Boolean = false,
    val towersMappedThisTrip: Int = 0,
    val cellStoreStats: CellStoreStats = CellStoreStats(0, 0L),
    val cellFetchCompleted: Boolean = false,
    val routeServerTowerCount: Int = 0,
    val destPreAlertEnabled: Boolean = false,
    val customAlertStopIndices: Set<Int> = emptySet(),
)

/**
 * Shared in-process bridge between [JourneyTrackingService] and the Compose ViewModel.
 */
object JourneySessionBridge {
    private val _activeSession = MutableStateFlow<ActiveJourneySession?>(null)
    val activeSession: StateFlow<ActiveJourneySession?> = _activeSession.asStateFlow()

    private val _completedSummary = MutableStateFlow<JourneySummaryData?>(null)
    val completedSummary: StateFlow<JourneySummaryData?> = _completedSummary.asStateFlow()

    fun configureSession(
        route: JourneyRouteOptionDto,
        originName: String,
        destinationName: String,
        serverUrl: String = DEFAULT_SERVER_URL,
        destPreAlertEnabled: Boolean = false,
    ) {
        _completedSummary.value = null
        _activeSession.value = ActiveJourneySession(
            route = route,
            originName = originName,
            destinationName = destinationName,
            serverUrl = serverUrl,
            startedAtMs = System.currentTimeMillis(),
            destPreAlertEnabled = destPreAlertEnabled,
            estimate = JourneyEstimateSnapshot(
                totalDistM = route.totalDistanceM,
                stopsLeftToDestination = (route.stops.size - 1).coerceAtLeast(0),
                distToNextStopM = route.stops.getOrNull(1)?.distanceFromOriginM ?: route.totalDistanceM,
                distToDestM = route.totalDistanceM,
            ),
        )
    }

    internal fun updateSession(transform: (ActiveJourneySession) -> ActiveJourneySession) {
        val current = _activeSession.value ?: return
        _activeSession.value = transform(current)
    }

    fun updateRouteMidJourney(
        route: JourneyRouteOptionDto,
        originName: String,
        destinationName: String,
        preserveProgress: Boolean,
    ) {
        val current = _activeSession.value ?: return
        val newTotal = maxOf(
            route.totalDistanceM,
            route.stops.lastOrNull()?.distanceFromOriginM ?: 0.0,
            route.polyline.lastOrNull()?.distM ?: 0.0,
        )
        val nextEstimate = if (preserveProgress) {
            val clampedDist = current.estimate.estimatedDistM.coerceIn(0.0, newTotal)
            val lastIdx = route.stops.lastIndex.coerceAtLeast(0)
            var curIdx = 0
            for (i in route.stops.indices) {
                if (route.stops[i].distanceFromOriginM <= clampedDist + 40.0) curIdx = i else break
            }
            val nextIdx = (curIdx + 1).coerceAtMost(lastIdx)
            val distToNext = (route.stops.getOrNull(nextIdx)?.distanceFromOriginM ?: newTotal) - clampedDist
            current.estimate.copy(
                totalDistM = newTotal,
                estimatedDistM = clampedDist,
                currentStopIndex = curIdx,
                nextStopIndex = nextIdx,
                stopsLeftToDestination = (lastIdx - curIdx).coerceAtLeast(0),
                distToNextStopM = distToNext.coerceAtLeast(0.0),
                distToDestM = (newTotal - clampedDist).coerceAtLeast(0.0),
            )
        } else {
            JourneyEstimateSnapshot(
                totalDistM = newTotal,
                stopsLeftToDestination = (route.stops.size - 1).coerceAtLeast(0),
                distToNextStopM = route.stops.getOrNull(1)?.distanceFromOriginM ?: newTotal,
                distToDestM = newTotal,
            )
        }
        _activeSession.value = current.copy(
            route = route,
            originName = originName,
            destinationName = destinationName,
            routeRevision = current.routeRevision + 1,
            preserveProgressOnUpdate = preserveProgress,
            estimate = nextEstimate,
            isOneStopDestinationBannerActive = false,
            customAlertStopIndices = emptySet(),
        )
    }

    internal fun finishWithSummary(summary: JourneySummaryData) {
        _completedSummary.value = summary
        _activeSession.value = null
    }

    fun clearCompletedSummary() {
        _completedSummary.value = null
    }

    fun cellStoreFile(context: Context): File = File(context.filesDir, "cell_tower_store.json")
}

class JourneyTrackingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val estimator = JourneyPositionEstimator()
    private val alertEvaluator = JourneyAlertEvaluator()
    private lateinit var cellStore: CellTowerStore

    private var gpsJob: Job? = null
    private var tickerJob: Job? = null
    private var routeCellDownloadJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeRouteKey: String? = null
    private var towersMappedThisTrip = 0
    private var lastGpsTagMs = 0L

    override fun onCreate() {
        super.onCreate()
        cellStore = CellTowerStore(JourneySessionBridge.cellStoreFile(applicationContext))
        cellStore.load()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_END_JOURNEY) {
            stopJourneyAndPublishSummary(arrived = false)
            return START_NOT_STICKY
        }

        val session = JourneySessionBridge.activeSession.value
        if (session == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        JourneyNotifier.ensureChannels(this)
        val initialNotif = JourneyNotifier.buildOngoingNotification(
            context = this,
            routeNumber = session.route.routeNumber,
            currentStopName = session.originName,
            nextStopName = session.route.stops.getOrNull(1)?.name ?: session.destinationName,
            stopsLeft = session.estimate.stopsLeftToDestination,
            minutesLeft = ceil(session.estimate.etaToDestSec / 60.0).toInt().coerceAtLeast(1),
            distanceLeftM = session.estimate.distToDestM,
            isPositionLost = false,
        )

        if (!startForegroundSafely(initialNotif)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val routeKey = "${session.route.routeId}:${session.routeRevision}"
        if (activeRouteKey != routeKey) {
            activeRouteKey = routeKey
            startTrackingLoops(session.route, preserveProgress = session.preserveProgressOnUpdate)
        }
        return START_STICKY
    }

    /**
     * Starts foreground mode with `location` when location permission is granted,
     * falling back to `dataSync` when denied or restricted on Android 14+.
     */
    private fun startForegroundSafely(notification: Notification): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            startForeground(JourneyNotifier.ONGOING_NOTIFICATION_ID, notification)
            return true
        }
        val preferredType = if (LocationHelper.hasLocationPermission(this)) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        return try {
            ServiceCompat.startForeground(
                this,
                JourneyNotifier.ONGOING_NOTIFICATION_ID,
                notification,
                preferredType,
            )
            true
        } catch (sec: SecurityException) {
            TelemetryManager.recordNonFatal(
                errorType = "JourneyFgsSecurityFallback",
                errorMessage = sec.message ?: "Location FGS security exception; falling back to dataSync",
                throwable = sec,
                screen = "JOURNEY_TRACK",
            )
            try {
                ServiceCompat.startForeground(
                    this,
                    JourneyNotifier.ONGOING_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
                true
            } catch (fallbackEx: Exception) {
                TelemetryManager.recordNonFatal(
                    errorType = "JourneyFgsFallbackFailed",
                    errorMessage = fallbackEx.message ?: "Failed to start JourneyTrackingService foreground fallback",
                    throwable = fallbackEx,
                    screen = "JOURNEY_TRACK",
                )
                false
            }
        } catch (ex: Exception) {
            TelemetryManager.recordNonFatal(
                errorType = "JourneyFgsStartFailed",
                errorMessage = ex.message ?: "Failed to start JourneyTrackingService in foreground",
                throwable = ex,
                screen = "JOURNEY_TRACK",
            )
            false
        }
    }

    private fun startTrackingLoops(
        route: JourneyRouteOptionDto,
        preserveProgress: Boolean = false,
    ) {
        gpsJob?.cancel()
        tickerJob?.cancel()
        routeCellDownloadJob?.cancel()
        acquireTrackingWakeLock()
        if (preserveProgress) {
            estimator.updateRoutePreservingProgress(route.stops, route.polyline)
        } else {
            estimator.reset(route.stops, route.polyline)
        }
        alertEvaluator.reset()

        JourneySessionBridge.updateSession {
            it.copy(cellStoreStats = cellStore.stats())
        }

        val serverUrl = JourneySessionBridge.activeSession.value?.serverUrl ?: DEFAULT_SERVER_URL
        routeCellDownloadJob = serviceScope.launch(Dispatchers.IO) {
            var fetchedCount = 0
            runCatching {
                val stopIds = route.stops.map { it.stopId }
                val resp = CityZipApiClient().fetchCellTowersByStops(serverUrl, stopIds)
                fetchedCount = resp.records.size
                if (resp.records.isNotEmpty()) {
                    val records = resp.records.map {
                        CellTowerRecord(
                            key = it.key,
                            meanLat = it.meanLat,
                            meanLon = it.meanLon,
                            spreadRadiusM = it.spreadRadiusM,
                            sampleCount = it.sampleCount,
                            lastSeenMs = it.lastSeenMs,
                            stopIds = it.stopIds,
                            pendingUpload = false,
                        )
                    }
                    val merged = cellStore.mergeDownloadedRecords(records)
                    if (merged > 0) {
                        cellStore.flushIfDirty()
                    }
                }
            }
            JourneySessionBridge.updateSession {
                it.copy(
                    cellStoreStats = cellStore.stats(),
                    cellFetchCompleted = true,
                    routeServerTowerCount = fetchedCount,
                )
            }
            // Immediately attempt cell-tower localization with freshly downloaded route towers
            val cells = CellTowerScanner.scanCells(applicationContext)
            if (cells.isNotEmpty()) {
                val currentSess = JourneySessionBridge.activeSession.value
                if (currentSess != null) {
                    val match = cellStore.estimateRoutePosition(
                        cells,
                        currentSess.route.stops,
                        currentSess.estimate.estimatedDistM,
                    )
                    if (match != null) {
                        estimator.onCellTowerEstimate(match.estimatedDistM, match.spreadM, System.currentTimeMillis())
                    }
                }
            }
        }

        gpsJob = serviceScope.launch {
            LocationHelper.highAccuracyLocationFlow(applicationContext)
                .catch { }
                .collect { loc ->
                    val now = System.currentTimeMillis()
                    val highConf = estimator.onGpsSample(
                        lat = loc.latitude,
                        lon = loc.longitude,
                        accuracyM = loc.accuracy,
                        reportedSpeedMps = if (loc.hasSpeed()) loc.speed else null,
                        nowMs = now,
                    )
                    if (highConf && (now - lastGpsTagMs) >= 8_000L) {
                        lastGpsTagMs = now
                        val cells = CellTowerScanner.scanCells(applicationContext)
                        if (cells.isNotEmpty()) {
                            val nearbyIds = nearestStopIds(loc.latitude, loc.longitude, route.stops)
                            val updated = cellStore.recordObservation(
                                lat = loc.latitude,
                                lon = loc.longitude,
                                nearbyStopIds = nearbyIds,
                                observedCells = cells,
                                nowMs = now,
                            )
                            if (updated > 0) {
                                towersMappedThisTrip += updated
                            }
                        }
                    }
                }
        }

        tickerJob = serviceScope.launch {
            var tickCount = 0
            while (isActive) {
                val now = System.currentTimeMillis()
                val session = JourneySessionBridge.activeSession.value ?: break
                val currentStops = session.route.stops

                // Every 4 seconds, scan cell towers as backup localization
                if (tickCount % 4 == 0) {
                    val cells = CellTowerScanner.scanCells(applicationContext)
                    if (cells.isNotEmpty()) {
                        val hintDist = session.estimate.estimatedDistM
                        val match = cellStore.estimateRoutePosition(cells, currentStops, hintDist)
                        if (match != null) {
                            estimator.onCellTowerEstimate(match.estimatedDistM, match.spreadM, now)
                        }
                    }
                }

                // Flush cell store periodically (every 60s) without disk churn
                if (tickCount > 0 && tickCount % 60 == 0) {
                    cellStore.flushIfDirty(now)
                }

                val locEnabled = LocationHelper.isSystemLocationEnabled(applicationContext)
                val snapshot = estimator.tick(
                    nowMs = now,
                    isSystemLocationEnabled = locEnabled,
                    cellFetchCompleted = session.cellFetchCompleted,
                    hasRouteCellCoverage = session.routeServerTowerCount > 0,
                )

                val alerts = alertEvaluator.evaluate(
                    snapshot = snapshot,
                    stops = currentStops,
                    customAlertStopIndices = session.customAlertStopIndices,
                )
                val alertMode = currentAlertMode()
                val destPreAlertEnabled = session.destPreAlertEnabled
                var destBannerActive = session.isOneStopDestinationBannerActive
                for (alert in alerts) {
                    when (alert) {
                        is JourneyAlertEvent.CustomStopApproaching -> {
                            JourneyNotifier.showCustomStopApproachingAlert(applicationContext, alert)
                        }
                        is JourneyAlertEvent.StopApproachingTwoMin -> {
                            when (alertMode) {
                                JourneyAlertMode.OFF,
                                JourneyAlertMode.DESTINATION_ONLY -> Unit
                                JourneyAlertMode.SILENT_EVERY_STOP,
                                JourneyAlertMode.SILENT_STOPS_ALERT_DESTINATION -> {
                                    JourneyNotifier.showStopApproachingAlert(applicationContext, alert, silent = true)
                                }
                                JourneyAlertMode.ALERT_EVERY_STOP -> {
                                    JourneyNotifier.showStopApproachingAlert(applicationContext, alert, silent = false)
                                }
                            }
                        }
                        is JourneyAlertEvent.ThreeStopsBeforeDestination -> {
                            if (destPreAlertEnabled) {
                                JourneyNotifier.showThreeStopsBeforeDestinationAlert(
                                    applicationContext,
                                    alert,
                                    silent = false,
                                )
                            } else if (alertMode == JourneyAlertMode.SILENT_EVERY_STOP) {
                                JourneyNotifier.showThreeStopsBeforeDestinationAlert(
                                    applicationContext,
                                    alert,
                                    silent = true,
                                )
                            }
                        }
                        is JourneyAlertEvent.TwoStopsBeforeDestination -> {
                            if (destPreAlertEnabled) {
                                JourneyNotifier.showTwoStopsBeforeDestinationAlert(
                                    applicationContext,
                                    alert,
                                    silent = false,
                                )
                            } else if (alertMode == JourneyAlertMode.SILENT_EVERY_STOP) {
                                JourneyNotifier.showTwoStopsBeforeDestinationAlert(
                                    applicationContext,
                                    alert,
                                    silent = true,
                                )
                            }
                        }
                        is JourneyAlertEvent.OneStopBeforeDestination -> {
                            destBannerActive = true
                            if (destPreAlertEnabled) {
                                JourneyNotifier.showDestinationImminentAlert(
                                    applicationContext,
                                    alert,
                                    silent = false,
                                )
                            } else if (alertMode == JourneyAlertMode.SILENT_EVERY_STOP) {
                                JourneyNotifier.showDestinationImminentAlert(
                                    applicationContext,
                                    alert,
                                    silent = true,
                                )
                            }
                        }
                    }
                }

                JourneySessionBridge.updateSession {
                    it.copy(
                        estimate = snapshot,
                        isOneStopDestinationBannerActive = destBannerActive,
                        towersMappedThisTrip = towersMappedThisTrip,
                        cellStoreStats = cellStore.stats(),
                    )
                }

                if (tickCount % 3 == 0) {
                    val curStopName = currentStops.getOrNull(snapshot.currentStopIndex)?.name ?: session.originName
                    val nextStopName = currentStops.getOrNull(snapshot.nextStopIndex)?.name ?: session.destinationName
                    val minsLeft = ceil(snapshot.etaToDestSec / 60.0).toInt().coerceAtLeast(1)
                    val notif = JourneyNotifier.buildOngoingNotification(
                        context = applicationContext,
                        routeNumber = session.route.routeNumber,
                        currentStopName = curStopName,
                        nextStopName = nextStopName,
                        stopsLeft = snapshot.stopsLeftToDestination,
                        minutesLeft = minsLeft,
                        distanceLeftM = snapshot.distToDestM,
                        isPositionLost = snapshot.isPositionLost,
                    )
                    NotificationManagerCompat.from(applicationContext)
                        .notify(JourneyNotifier.ONGOING_NOTIFICATION_ID, notif)
                }

                if (snapshot.hasArrivedAtDestination) {
                    stopJourneyAndPublishSummary(arrived = true)
                    break
                }

                tickCount += 1
                delay(1_000L)
            }
        }
    }

    private fun currentAlertMode(): JourneyAlertMode {
        val prefs = applicationContext.getSharedPreferences("delhi_bus_prefs", Context.MODE_PRIVATE)
        val level = prefs.getInt("journey_alert_mode_v1", JourneyAlertMode.ALERT_EVERY_STOP.level)
        return JourneyAlertMode.fromLevel(level)
    }

    private fun nearestStopIds(lat: Double, lon: Double, stops: List<JourneyStopDto>): List<String> {
        return stops
            .filter { it.lat != 0.0 || it.lon != 0.0 }
            .map { it.stopId to JourneyPositionEstimator.approxDistM(lat, lon, it.lat, it.lon) }
            .filter { it.second <= 650.0 }
            .sortedBy { it.second }
            .take(4)
            .map { it.first }
    }

    private fun acquireTrackingWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val lock = wakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "CityZip:JourneyTrackingWakeLock",
            ).apply {
                setReferenceCounted(false)
            }
            wakeLock = lock
            if (!lock.isHeld) {
                lock.acquire(4L * 60L * 60L * 1000L)
            }
        }
    }

    private fun releaseTrackingWakeLock() {
        runCatching {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
        }
    }

    private fun stopJourneyAndPublishSummary(arrived: Boolean) {
        gpsJob?.cancel()
        tickerJob?.cancel()
        routeCellDownloadJob?.cancel()
        releaseTrackingWakeLock()
        cellStore.flushIfDirty()
        val stats = cellStore.stats()
        val session = JourneySessionBridge.activeSession.value
        if (session != null) {
            val durationSec = ((System.currentTimeMillis() - session.startedAtMs) / 1000L).coerceAtLeast(0L)
            val totalStops = session.route.stops.size
            val completedStops = if (arrived) {
                totalStops
            } else {
                (session.estimate.currentStopIndex + 1).coerceIn(1, totalStops.coerceAtLeast(1))
            }
            JourneySessionBridge.finishWithSummary(
                JourneySummaryData(
                    routeNumber = session.route.routeNumber,
                    originName = session.originName,
                    destinationName = session.destinationName,
                    durationSec = durationSec,
                    distanceTraveledM = session.estimate.estimatedDistM,
                    stopsCompleted = completedStops,
                    totalStops = totalStops,
                    arrivedAtDestination = arrived,
                    towersMappedThisTrip = towersMappedThisTrip,
                    totalStoredTowers = stats.towerCount,
                    cellStoreSizeBytes = stats.sizeBytes,
                )
            )
        }
        JourneyNotifier.cancelAllJourneyNotifications(applicationContext)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        gpsJob?.cancel()
        tickerJob?.cancel()
        routeCellDownloadJob?.cancel()
        releaseTrackingWakeLock()
        cellStore.flushIfDirty()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_END_JOURNEY = "com.cityzip.live.action.END_JOURNEY"
    }
}

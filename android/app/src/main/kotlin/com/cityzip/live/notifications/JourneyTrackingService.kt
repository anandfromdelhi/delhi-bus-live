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
import com.cityzip.live.R
import com.cityzip.live.audio.MetroAudioEvent
import com.cityzip.live.audio.MetroAudioListenerEngine
import com.cityzip.live.localizedFor
import com.cityzip.live.location.CellStoreStats
import com.cityzip.live.location.CellTowerRecord
import com.cityzip.live.location.CellTowerScanner
import com.cityzip.live.location.CellTowerStore
import com.cityzip.live.location.CellTowerSyncWorker
import com.cityzip.live.location.JourneyEstimateSnapshot
import com.cityzip.live.location.JourneyPositionEstimator
import com.cityzip.live.location.LocationHelper
import com.cityzip.live.model.CellTowerSyncDto
import com.cityzip.live.model.JourneyAlertMode
import com.cityzip.live.model.JourneyRouteOptionDto
import com.cityzip.live.model.JourneyStopDto
import com.cityzip.live.model.JourneySummaryData
import com.cityzip.live.model.MetroJourneyRouteOptionDto
import com.cityzip.live.model.MetroObservationSyncDto
import com.cityzip.live.model.MetroStationDetailsResponse
import com.cityzip.live.model.TransitMode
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
    val transitMode: TransitMode = TransitMode.BUS,
    val metroRoute: MetroJourneyRouteOptionDto? = null,
    val metroFromStation: MetroStationDetailsResponse? = null,
    val metroToStation: MetroStationDetailsResponse? = null,
    val routeRevision: Int = 0,
    val preserveProgressOnUpdate: Boolean = false,
    val estimate: JourneyEstimateSnapshot = JourneyEstimateSnapshot(),
    val isOneStopDestinationBannerActive: Boolean = false,
    val towersMappedThisTrip: Int = 0,
    val cellStoreStats: CellStoreStats = CellStoreStats(0, 0L),
    val cellFetchCompleted: Boolean = false,
    val routeServerTowerCount: Int = 0,
    val isGpsPausedForCellOnly: Boolean = false,
    val destPreAlertEnabled: Boolean = false,
    val customAlertStopIndices: Set<Int> = emptySet(),
    val arrivalPromptPending: Boolean = false,
    val arrivalPromptDismissed: Boolean = false,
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
        transitMode: TransitMode = TransitMode.BUS,
        metroRoute: MetroJourneyRouteOptionDto? = null,
        metroFromStation: MetroStationDetailsResponse? = null,
        metroToStation: MetroStationDetailsResponse? = null,
    ) {
        _completedSummary.value = null
        _activeSession.value = ActiveJourneySession(
            route = route,
            originName = originName,
            destinationName = destinationName,
            serverUrl = serverUrl,
            startedAtMs = System.currentTimeMillis(),
            transitMode = transitMode,
            metroRoute = metroRoute,
            metroFromStation = metroFromStation,
            metroToStation = metroToStation,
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

    fun dismissArrivalPrompt() {
        updateSession {
            it.copy(arrivalPromptPending = false, arrivalPromptDismissed = true)
        }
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
    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val estimator = JourneyPositionEstimator()
    private val alertEvaluator = JourneyAlertEvaluator()
    private lateinit var cellStore: CellTowerStore
    private lateinit var audioEngine: MetroAudioListenerEngine
    private val pendingMetroObs = mutableListOf<MetroObservationSyncDto>()

    private var gpsJob: Job? = null
    private var tickerJob: Job? = null
    private var routeCellDownloadJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var activeRouteKey: String? = null
    private var towersMappedThisTrip = 0
    private var lastGpsTagMs = 0L
    private var bubbleFlashSeq = 0L
    private var lastFlashHeadline = ""
    private var lastFlashSubline = ""
    private var lastFlashInterchange = false
    private var arrivalPromptNotified = false
    private var lastFreshGpsLat: Double? = null
    private var lastFreshGpsLon: Double? = null
    private var lastFreshGpsMs: Long = 0L
    private var lastFreshGpsSpeedMps: Float? = null

    override fun onCreate() {
        super.onCreate()
        cellStore = CellTowerStore(JourneySessionBridge.cellStoreFile(applicationContext))
        cellStore.load()
        audioEngine = MetroAudioListenerEngine(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_END_JOURNEY) {
            stopJourneyAndPublishSummary(arrived = false)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CONFIRM_ARRIVAL) {
            stopJourneyAndPublishSummary(arrived = true)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_TOGGLE_METRO_MIC) {
            syncMetroAudioListenerState()
            return START_STICKY
        }
        if (intent?.action == ACTION_TOGGLE_GPS_PAUSE) {
            val curSess = JourneySessionBridge.activeSession.value ?: return START_STICKY
            val nextPaused = !curSess.isGpsPausedForCellOnly
            JourneySessionBridge.updateSession { it.copy(isGpsPausedForCellOnly = nextPaused) }
            if (nextPaused) {
                gpsJob?.cancel()
                gpsJob = null
            } else {
                startGpsJob(curSess.route)
            }
            return START_STICKY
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

        if (!startForegroundSafely(initialNotif, session.transitMode)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val routeKey = "${session.route.routeId}:${session.routeRevision}"
        if (activeRouteKey != routeKey) {
            activeRouteKey = routeKey
            startTrackingLoops(
                route = session.route,
                transitMode = session.transitMode,
                preserveProgress = session.preserveProgressOnUpdate,
            )
            if (shouldAutoStartFloatingBubble()) {
                FloatingJourneyBubbleService.startIfAllowed(applicationContext)
            }
        }
        syncMetroAudioListenerState()
        return START_STICKY
    }

    /**
     * Starts foreground mode with `location` (and `microphone` when Metro mic listening is
     * enabled and permitted), falling back cleanly on Android 14+.
     */
    private fun startForegroundSafely(
        notification: Notification,
        transitMode: TransitMode,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            startForeground(JourneyNotifier.ONGOING_NOTIFICATION_ID, notification)
            return true
        }
        var preferredType = if (LocationHelper.hasLocationPermission(this)) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            transitMode == TransitMode.METRO &&
            isMetroMicEnabled() &&
            audioEngine.hasRecordPermission()
        ) {
            preferredType = preferredType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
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
                errorMessage = sec.message ?: "Location/Mic FGS security exception; falling back to dataSync",
                throwable = sec,
                screen = "JOURNEY_TRACK",
            )
            try {
                val safeFallbackType = if (LocationHelper.hasLocationPermission(this)) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                }
                ServiceCompat.startForeground(
                    this,
                    JourneyNotifier.ONGOING_NOTIFICATION_ID,
                    notification,
                    safeFallbackType,
                )
                true
            } catch (fallbackEx: Exception) {
                try {
                    ServiceCompat.startForeground(
                        this,
                        JourneyNotifier.ONGOING_NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                    )
                    true
                } catch (innerEx: Exception) {
                    TelemetryManager.recordNonFatal(
                        errorType = "JourneyFgsFallbackFailed",
                        errorMessage = innerEx.message ?: "Failed to start JourneyTrackingService foreground fallback",
                        throwable = innerEx,
                        screen = "JOURNEY_TRACK",
                    )
                    false
                }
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

    private fun startGpsJob(route: JourneyRouteOptionDto) {
        gpsJob?.cancel()
        gpsJob = serviceScope.launch {
            LocationHelper.highAccuracyLocationFlow(applicationContext)
                .catch { }
                .collect { loc ->
                    val now = System.currentTimeMillis()
                    if (loc.accuracy <= 65f) {
                        lastFreshGpsLat = loc.latitude
                        lastFreshGpsLon = loc.longitude
                        lastFreshGpsMs = now
                        lastFreshGpsSpeedMps = if (loc.hasSpeed()) loc.speed.coerceAtLeast(0f) else null
                    }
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
    }

    private fun startTrackingLoops(
        route: JourneyRouteOptionDto,
        transitMode: TransitMode = TransitMode.BUS,
        preserveProgress: Boolean = false,
    ) {
        gpsJob?.cancel()
        tickerJob?.cancel()
        routeCellDownloadJob?.cancel()
        arrivalPromptNotified = false
        lastFreshGpsLat = null
        lastFreshGpsLon = null
        lastFreshGpsMs = 0L
        lastFreshGpsSpeedMps = null
        acquireTrackingWakeLock()
        if (preserveProgress) {
            estimator.updateRoutePreservingProgress(route.stops, route.polyline)
        } else {
            estimator.reset(route.stops, route.polyline, transitMode = transitMode)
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

        startGpsJob(route)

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

                // Flush cell store periodically (every 60s) and sync pending observations/towers
                if (tickCount > 0 && tickCount % 60 == 0) {
                    cellStore.flushIfDirty(now)
                    flushPendingCrowdsourcing(session.serverUrl)
                }

                val locEnabled = LocationHelper.isSystemLocationEnabled(applicationContext)
                val rawSnapshot = estimator.tick(
                    nowMs = now,
                    isSystemLocationEnabled = locEnabled,
                    cellFetchCompleted = session.cellFetchCompleted,
                    hasRouteCellCoverage = session.routeServerTowerCount > 0,
                )
                val freshGpsSpeed = if (locEnabled && (now - lastFreshGpsMs) <= 8_000L) {
                    lastFreshGpsSpeedMps
                } else {
                    null
                }
                val snapshot = rawSnapshot.copy(gpsSpeedMps = freshGpsSpeed)

                val alerts = alertEvaluator.evaluate(
                    snapshot = snapshot,
                    stops = currentStops,
                    customAlertStopIndices = session.customAlertStopIndices,
                    transitMode = session.transitMode,
                    preArrivalLeadSec = currentPreArrivalLeadSec(),
                )
                val alertMode = currentAlertMode()
                val destPreAlertEnabled = session.destPreAlertEnabled
                var destBannerActive = session.isOneStopDestinationBannerActive
                val lCtx = applicationContext.localizedFor()
                for (alert in alerts) {
                    when (alert) {
                        is JourneyAlertEvent.CustomStopApproaching -> {
                            JourneyNotifier.showCustomStopApproachingAlert(applicationContext, alert)
                            triggerBubbleFlash(
                                headline = lCtx.getString(R.string.bubble_flash_next_station, alert.stopName),
                                subline = lCtx.getString(
                                    R.string.bubble_flash_left_sub,
                                    snapshot.stopsLeftToDestination,
                                ),
                                isInterchange = false,
                            )
                        }
                        is JourneyAlertEvent.InterchangeApproaching -> {
                            val silent = alertMode == JourneyAlertMode.OFF ||
                                alertMode == JourneyAlertMode.SILENT_EVERY_STOP
                            JourneyNotifier.showInterchangeApproachingAlert(
                                applicationContext,
                                alert,
                                silent = silent,
                            )
                            triggerBubbleFlash(
                                headline = lCtx.getString(R.string.bubble_flash_interchange, alert.stationName),
                                subline = lCtx.getString(
                                    R.string.bubble_flash_change_sub,
                                    alert.nextLineName,
                                    alert.stopsLeftToDestination,
                                ),
                                isInterchange = true,
                            )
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
                                    val silentForMetro = session.transitMode == TransitMode.METRO
                                    JourneyNotifier.showStopApproachingAlert(
                                        applicationContext,
                                        alert,
                                        silent = silentForMetro,
                                    )
                                }
                            }
                            triggerBubbleFlash(
                                headline = lCtx.getString(R.string.bubble_flash_next_station, alert.nextStopName),
                                subline = lCtx.getString(
                                    R.string.bubble_flash_left_sub,
                                    alert.stopsLeftToDestination,
                                ),
                                isInterchange = false,
                            )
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
                            triggerBubbleFlash(
                                headline = lCtx.getString(R.string.bubble_flash_next_station, alert.thirdLastStopName),
                                subline = lCtx.getString(R.string.bubble_flash_left_sub, 3),
                                isInterchange = false,
                            )
                        }
                        is JourneyAlertEvent.TwoStopsBeforeDestination -> {
                            val loudDest = destPreAlertEnabled ||
                                alertMode == JourneyAlertMode.SILENT_STOPS_ALERT_DESTINATION ||
                                alertMode == JourneyAlertMode.ALERT_EVERY_STOP ||
                                alertMode == JourneyAlertMode.DESTINATION_ONLY
                            if (loudDest && alertMode != JourneyAlertMode.OFF) {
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
                            triggerBubbleFlash(
                                headline = lCtx.getString(R.string.bubble_flash_next_station, alert.nextStopName),
                                subline = lCtx.getString(R.string.bubble_flash_left_sub, 2),
                                isInterchange = false,
                            )
                        }
                        is JourneyAlertEvent.OneStopBeforeDestination -> {
                            destBannerActive = true
                            val loudDest = destPreAlertEnabled ||
                                alertMode == JourneyAlertMode.SILENT_STOPS_ALERT_DESTINATION ||
                                alertMode == JourneyAlertMode.ALERT_EVERY_STOP ||
                                alertMode == JourneyAlertMode.DESTINATION_ONLY
                            if (loudDest && alertMode != JourneyAlertMode.OFF) {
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
                            triggerBubbleFlash(
                                headline = lCtx.getString(R.string.bubble_flash_dest_soon, alert.destinationName),
                                subline = lCtx.getString(R.string.bubble_flash_left_sub, 1),
                                isInterchange = false,
                            )
                        }
                    }
                }

                val curStopName = currentStops.getOrNull(snapshot.currentStopIndex)?.name ?: session.originName
                val nextStopObj = currentStops.getOrNull(snapshot.nextStopIndex)
                val nextStopName = nextStopObj?.name ?: session.destinationName
                val minsLeft = ceil(snapshot.etaToDestSec / 60.0).toInt().coerceAtLeast(1)
                val resolvedDoorSide = snapshot.activeDoorSide ?: nextStopObj?.doorSide

                var promptPending = session.arrivalPromptPending
                if (snapshot.hasArrivedAtDestination && !arrivalPromptNotified) {
                    arrivalPromptNotified = true
                    if (!session.arrivalPromptDismissed) {
                        promptPending = true
                    }
                    JourneyNotifier.showArrivalConfirmNotification(applicationContext, session.destinationName)
                    triggerBubbleFlash(
                        headline = lCtx.getString(R.string.notif_arrived_confirm_title, session.destinationName),
                        subline = lCtx.getString(R.string.btn_confirm_arrival_end),
                        isInterchange = false,
                    )
                }

                FloatingBubbleBridge.update(
                    FloatingBubbleState(
                        transitMode = session.transitMode,
                        routeBadge = session.route.routeNumber,
                        currentStopName = curStopName,
                        nextStopName = nextStopName,
                        stopsLeft = snapshot.stopsLeftToDestination,
                        minutesLeft = minsLeft,
                        doorSide = resolvedDoorSide,
                        isDelayed = snapshot.isDelayed,
                        flashSeq = bubbleFlashSeq,
                        flashHeadline = lastFlashHeadline,
                        flashSubline = lastFlashSubline,
                        isInterchangeFlash = lastFlashInterchange,
                    )
                )

                JourneySessionBridge.updateSession {
                    it.copy(
                        estimate = snapshot,
                        isOneStopDestinationBannerActive = destBannerActive,
                        towersMappedThisTrip = towersMappedThisTrip,
                        cellStoreStats = cellStore.stats(),
                        arrivalPromptPending = promptPending,
                    )
                }

                if (tickCount % 3 == 0) {
                    val notif = JourneyNotifier.buildOngoingNotification(
                        context = applicationContext,
                        routeNumber = session.route.routeNumber,
                        currentStopName = curStopName,
                        nextStopName = nextStopName,
                        stopsLeft = snapshot.stopsLeftToDestination,
                        minutesLeft = minsLeft,
                        distanceLeftM = snapshot.distToDestM,
                        isPositionLost = snapshot.isPositionLost,
                        doorSide = resolvedDoorSide,
                    )
                    NotificationManagerCompat.from(applicationContext)
                        .notify(JourneyNotifier.ONGOING_NOTIFICATION_ID, notif)
                }

                // Auto-end only after arrival has been reached AND fresh GPS confirms user exited the stop/station area
                if (snapshot.hasArrivedAtDestination && arrivalPromptNotified) {
                    val destStop = currentStops.lastOrNull()
                    val gLat = lastFreshGpsLat
                    val gLon = lastFreshGpsLon
                    val gpsExitDistM = if (
                        destStop != null &&
                        (destStop.lat != 0.0 || destStop.lon != 0.0) &&
                        gLat != null &&
                        gLon != null &&
                        (now - lastFreshGpsMs) <= 10_000L
                    ) {
                        JourneyPositionEstimator.approxDistM(gLat, gLon, destStop.lat, destStop.lon)
                    } else {
                        0.0
                    }
                    val exitThresholdM = if (session.transitMode == TransitMode.METRO) 220.0 else 180.0
                    if (gpsExitDistM > exitThresholdM) {
                        stopJourneyAndPublishSummary(arrived = true)
                        break
                    }
                }

                tickCount += 1
                delay(1_000L)
            }
        }
    }

    private fun triggerBubbleFlash(
        headline: String,
        subline: String,
        isInterchange: Boolean,
    ) {
        bubbleFlashSeq += 1L
        lastFlashHeadline = headline
        lastFlashSubline = subline
        lastFlashInterchange = isInterchange
    }

    private fun currentAlertMode(): JourneyAlertMode {
        val prefs = applicationContext.getSharedPreferences("delhi_bus_prefs", Context.MODE_PRIVATE)
        val level = prefs.getInt("journey_alert_mode_v1", JourneyAlertMode.ALERT_EVERY_STOP.level)
        return JourneyAlertMode.fromLevel(level)
    }

    private fun currentPreArrivalLeadSec(): Int {
        val prefs = applicationContext.getSharedPreferences("delhi_bus_prefs", Context.MODE_PRIVATE)
        return prefs.getInt("pre_arrival_lead_sec_v1", 35).coerceIn(15, 90)
    }

    private fun isMetroMicEnabled(): Boolean {
        val prefs = applicationContext.getSharedPreferences("delhi_bus_prefs", Context.MODE_PRIVATE)
        return prefs.getBoolean("metro_mic_listener_v1", true)
    }

    private fun syncMetroAudioListenerState() {
        val session = JourneySessionBridge.activeSession.value
        val shouldListen = session != null &&
            session.transitMode == TransitMode.METRO &&
            isMetroMicEnabled() &&
            audioEngine.hasRecordPermission()

        if (!shouldListen) {
            audioEngine.stop()
            return
        }
        if (audioEngine.isListening) return

        audioEngine.start(
            scope = serviceScope,
            stopsProvider = { JourneySessionBridge.activeSession.value?.route?.stops.orEmpty() },
            currentIndexProvider = { JourneySessionBridge.activeSession.value?.estimate?.currentStopIndex ?: 0 },
            onAnnouncementDetected = { event ->
                serviceScope.launch {
                    handleMetroAudioEvent(event)
                }
            },
        )
    }

    private suspend fun handleMetroAudioEvent(event: MetroAudioEvent) {
        val session = JourneySessionBridge.activeSession.value ?: return
        if (session.transitMode != TransitMode.METRO) return
        val stops = session.route.stops
        val targetIdx = event.matchedStopIndex ?: session.estimate.nextStopIndex.coerceIn(0, (stops.size - 1).coerceAtLeast(0))
        val targetStop = stops.getOrNull(targetIdx)

        estimator.onAudioAnnouncementEstimate(
            stopIndex = targetIdx,
            isApproaching = event.isApproaching,
            doorSide = event.doorSide,
            isDelay = event.isDelayCue,
            delayReason = event.delayReason,
        )

        if (targetStop != null && (targetStop.lat != 0.0 || targetStop.lon != 0.0)) {
            // Pair live cellular towers with the station identified from the announcement (works with zero GPS in tunnels)
            val cells = CellTowerScanner.scanCells(applicationContext)
            if (cells.isNotEmpty()) {
                val updated = cellStore.recordObservation(
                    lat = targetStop.lat,
                    lon = targetStop.lon,
                    nearbyStopIds = listOf(targetStop.stopId),
                    observedCells = cells,
                    force = true,
                    source = "audio_announcement",
                )
                if (updated > 0) {
                    towersMappedThisTrip += updated
                }
            }

            val eventKind = when {
                event.isDelayCue -> "delay"
                event.isApproaching -> "approaching"
                else -> "arrived"
            }
            val obs = MetroObservationSyncDto(
                stationId = targetStop.stopId.removePrefix("metro:"),
                stationName = targetStop.name,
                lineKey = targetStop.lineKey,
                directionHeadsign = targetStop.directionHeadsign,
                doorSide = event.doorSide.orEmpty(),
                delayNote = if (event.isDelayCue) event.delayReason else "",
                eventKind = eventKind,
                cellKeys = cells.take(12).map { it.key },
                source = "audio_announcement",
                observedAtMs = System.currentTimeMillis(),
            )
            synchronized(pendingMetroObs) {
                pendingMetroObs.add(obs)
            }
            TelemetryManager.trackEvent(
                "metro_audio_lock",
                mapOf(
                    "station" to targetStop.name,
                    "kind" to eventKind,
                    "cells" to cells.size.toString(),
                    "door" to event.doorSide.orEmpty(),
                ),
            )
            cellStore.flushIfDirty()
            flushPendingCrowdsourcing(session.serverUrl)
        }
    }

    private fun flushPendingCrowdsourcing(serverUrl: String) {
        uploadScope.launch {
            val obsSnapshot = synchronized(pendingMetroObs) { pendingMetroObs.toList() }
            if (obsSnapshot.isNotEmpty()) {
                runCatching {
                    CityZipApiClient().uploadMetroObservations(serverUrl, obsSnapshot)
                    synchronized(pendingMetroObs) {
                        pendingMetroObs.removeAll(obsSnapshot.toSet())
                    }
                }
            }
            val pendingCells = cellStore.recordsPendingUpload(limit = 150)
            if (pendingCells.isNotEmpty()) {
                val dtos = pendingCells.map {
                    CellTowerSyncDto(
                        key = it.key,
                        meanLat = it.meanLat,
                        meanLon = it.meanLon,
                        spreadRadiusM = it.spreadRadiusM,
                        sampleCount = it.sampleCount,
                        lastSeenMs = it.lastSeenMs,
                        stopIds = it.stopIds,
                        source = it.source,
                    )
                }
                runCatching {
                    CityZipApiClient().uploadCellTowers(serverUrl, dtos)
                    cellStore.markUploaded(pendingCells.map { it.key })
                    cellStore.flushIfDirty()
                }.onFailure {
                    cellStore.flushIfDirty()
                    runCatching { CellTowerSyncWorker.enqueueOneTimeUpload(applicationContext) }
                }
            }
        }
    }

    private fun shouldAutoStartFloatingBubble(): Boolean {
        val prefs = applicationContext.getSharedPreferences("delhi_bus_prefs", Context.MODE_PRIVATE)
        return prefs.getBoolean("floating_bubble_enabled_v1", false) &&
            prefs.getBoolean("auto_start_bubble_v1", true)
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
        audioEngine.stop()
        releaseTrackingWakeLock()
        val activeSess = JourneySessionBridge.activeSession.value
        cellStore.flushIfDirty()
        if (activeSess != null) {
            flushPendingCrowdsourcing(activeSess.serverUrl)
        }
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
            val destStop = session.route.stops.lastOrNull()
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
                    transitMode = session.transitMode,
                    destinationStopId = destStop?.stopId.orEmpty(),
                    destinationLat = session.metroToStation?.lat ?: (destStop?.lat ?: 0.0),
                    destinationLon = session.metroToStation?.lon ?: (destStop?.lon ?: 0.0),
                    metroStationDetails = session.metroToStation,
                    fareTokenInr = session.metroRoute?.fare?.standardTokenInr,
                    fareSmartCardInr = session.metroRoute?.fare?.smartCardInr,
                )
            )
        }
        FloatingJourneyBubbleService.stop(applicationContext)
        FloatingBubbleBridge.clear()
        JourneyNotifier.cancelAllJourneyNotifications(applicationContext)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        gpsJob?.cancel()
        tickerJob?.cancel()
        routeCellDownloadJob?.cancel()
        audioEngine.release()
        releaseTrackingWakeLock()
        FloatingJourneyBubbleService.stop(applicationContext)
        FloatingBubbleBridge.clear()
        cellStore.flushIfDirty()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_END_JOURNEY = "com.cityzip.live.action.END_JOURNEY"
        const val ACTION_CONFIRM_ARRIVAL = "com.cityzip.live.action.CONFIRM_ARRIVAL"
        const val ACTION_TOGGLE_METRO_MIC = "com.cityzip.live.action.TOGGLE_METRO_MIC"
        const val ACTION_TOGGLE_GPS_PAUSE = "com.cityzip.live.action.TOGGLE_GPS_PAUSE"
    }
}

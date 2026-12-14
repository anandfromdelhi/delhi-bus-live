package com.cityzip.live.location

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cityzip.live.model.CellTowerSyncDto
import com.cityzip.live.network.CityZipApiClient
import com.cityzip.live.notifications.JourneySessionBridge
import com.cityzip.live.ui.corridor.DEFAULT_SERVER_URL
import java.util.concurrent.TimeUnit

/**
 * Uploads locally mapped cell-tower centroids once every 24 hours in the background.
 * Skips network I/O completely when there are no new local observations pending upload.
 */
class CellTowerSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = CellTowerStore(JourneySessionBridge.cellStoreFile(applicationContext))
        store.load()
        val pending = store.recordsPendingUpload(limit = 200)
        if (pending.isEmpty()) {
            return Result.success()
        }

        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val serverUrl = prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER_URL)
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_SERVER_URL

        return try {
            val api = CityZipApiClient()
            val dtos = pending.map {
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
            api.uploadCellTowers(serverUrl, dtos)
            store.markUploaded(pending.map { it.key })
            store.flushIfDirty()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "cell_tower_daily_upload"
        private const val PREFS_NAME = "delhi_bus_prefs"
        private const val KEY_SERVER_URL = "server_url"

        fun ensureDailySchedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<CellTowerSyncWorker>(24L, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun enqueueOneTimeUpload(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<CellTowerSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10L, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                "${UNIQUE_WORK_NAME}_now",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}

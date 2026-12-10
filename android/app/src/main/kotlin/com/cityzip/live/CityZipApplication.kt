package com.cityzip.live

import android.app.Application
import com.cityzip.live.telemetry.TelemetryManager
import com.cityzip.live.telemetry.TelemetrySyncWorker

class CityZipApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        TelemetryManager.init(this)
        runCatching { TelemetrySyncWorker.ensurePeriodicSchedule(this) }
        runCatching {
            if (TelemetryManager.hasPendingData(this)) {
                TelemetrySyncWorker.enqueueFlushWhenConnected(this)
            }
        }
    }
}

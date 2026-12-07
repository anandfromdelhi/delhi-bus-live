package com.delhibus.live

import android.app.Application
import com.delhibus.live.telemetry.TelemetryManager
import com.delhibus.live.telemetry.TelemetrySyncWorker

class DelhiBusApplication : Application() {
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

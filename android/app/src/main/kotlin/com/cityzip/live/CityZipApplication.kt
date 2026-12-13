package com.cityzip.live

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.cityzip.live.telemetry.TelemetryManager
import com.cityzip.live.telemetry.TelemetrySyncWorker

class CityZipApplication : Application(), SingletonImageLoader.Factory {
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

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
    }
}

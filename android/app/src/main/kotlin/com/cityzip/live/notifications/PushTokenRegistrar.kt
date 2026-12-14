package com.cityzip.live.notifications

import android.content.Context
import com.cityzip.live.APP_PREFS_NAME
import com.cityzip.live.network.CityZipApiClient
import com.cityzip.live.telemetry.TelemetryManager
import com.cityzip.live.ui.corridor.DEFAULT_SERVER_URL
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object PushTokenRegistrar {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun resolveServerUrl(context: Context): String {
        return context.getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE)
            .getString("server_url", null)
            ?.trim()
            ?.trimEnd('/')
            ?.takeIf { it.startsWith("https://") }
            ?: DEFAULT_SERVER_URL
    }

    fun syncCurrentTokenAsync(context: Context, serverUrl: String = resolveServerUrl(context)) {
        val appCtx = context.applicationContext
        TelemetryManager.init(appCtx)
        val userId = TelemetryManager.installIdOrNull() ?: return
        runCatching {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                if (!token.isNullOrBlank()) {
                    uploadTokenAsync(userId, token, serverUrl)
                }
            }
        }
    }

    fun uploadTokenAsync(userId: String, token: String, serverUrl: String) {
        scope.launch {
            runCatching {
                CityZipApiClient().registerPushToken(serverUrl, userId, token)
            }
        }
    }
}

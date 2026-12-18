package com.cityzip.live.feed

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Fetches, caches, and exposes server-scheduled announcements, ad banners, and live app config.
 */
object AppFeedManager {
    private const val PREFS_NAME = "cityzip_app_feed"
    private const val KEY_CACHED_FEED = "cached_feed_json"
    private const val KEY_DISMISSED_IDS = "dismissed_announcement_ids"
    private const val KEY_HISTORY = "announcement_history_json"
    private const val KEY_LAST_FETCH_MS = "last_fetch_ms"
    private const val KEY_BASE_URL = "last_base_url"
    private const val MAX_HISTORY = 50
    private const val REFRESH_MIN_INTERVAL_MS = 2 * 60 * 1000L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AppFeedUiState())
    val state: StateFlow<AppFeedUiState> = _state.asStateFlow()

    private val reportedImpressions = HashSet<String>()
    @Volatile
    private var initialized = false

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun currentVersionCode(context: Context): Int {
        return runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                info.versionCode
            }
        }.getOrDefault(0)
    }

    fun ensureLoaded(context: Context, serverUrl: String) {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    loadFromCacheLocked(context, serverUrl)
                    initialized = true
                }
            }
        }
    }

    fun refreshIfStaleAsync(context: Context, serverUrl: String, force: Boolean = false) {
        ensureLoaded(context, serverUrl)
        val now = System.currentTimeMillis()
        val last = _state.value.lastFetchedMs
        if (!force && last > 0L && (now - last) < REFRESH_MIN_INTERVAL_MS) {
            return
        }
        val appCtx = context.applicationContext
        scope.launch {
            fetchAndPersist(appCtx, serverUrl)
        }
    }

    private fun loadFromCacheLocked(context: Context, serverUrl: String) {
        val sp = prefs(context)
        val cachedRaw = sp.getString(KEY_CACHED_FEED, null)
        val cachedFeed = cachedRaw?.let {
            runCatching { json.decodeFromString<AppFeedResponseDto>(it) }.getOrNull()
        }
        val history = decodeHistory(sp.getString(KEY_HISTORY, null))
        val dismissed = sp.getStringSet(KEY_DISMISSED_IDS, emptySet())?.toSet().orEmpty()
        val savedBase = sp.getString(KEY_BASE_URL, null).orEmpty().ifBlank { serverUrl }
        val lastFetch = sp.getLong(KEY_LAST_FETCH_MS, 0L)

        _state.value = buildUiState(
            feed = cachedFeed,
            history = history,
            dismissedIds = dismissed,
            baseServerUrl = savedBase,
            lastFetchedMs = lastFetch,
            isLoading = false,
        )
    }

    private fun fetchAndPersist(context: Context, serverUrl: String) {
        val base = serverUrl.trim().trimEnd('/')
        if (base.isEmpty()) return
        _state.value = _state.value.copy(isLoading = true, baseServerUrl = base)

        val versionCode = currentVersionCode(context)
        val req = Request.Builder()
            .url("$base/api/app-feed?version_code=$versionCode")
            .get()
            .build()

        val feed = runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) null else json.decodeFromString<AppFeedResponseDto>(body)
            }
        }.getOrNull()

        if (feed == null) {
            _state.value = _state.value.copy(isLoading = false)
            return
        }

        val sp = prefs(context)
        val now = System.currentTimeMillis()
        val dismissed = sp.getStringSet(KEY_DISMISSED_IDS, emptySet())?.toSet().orEmpty()
        val existingHistory = decodeHistory(sp.getString(KEY_HISTORY, null))
        val mergedHistory = mergeAnnouncementHistory(existingHistory, feed.announcements, dismissed, now)

        sp.edit()
            .putString(KEY_CACHED_FEED, json.encodeToString(feed))
            .putString(KEY_HISTORY, json.encodeToString(mergedHistory))
            .putString(KEY_BASE_URL, base)
            .putLong(KEY_LAST_FETCH_MS, now)
            .apply()

        _state.value = buildUiState(
            feed = feed,
            history = mergedHistory,
            dismissedIds = dismissed,
            baseServerUrl = base,
            lastFetchedMs = now,
            isLoading = false,
        )
    }

    fun dismissAnnouncement(context: Context, announcementId: String) {
        val appCtx = context.applicationContext
        val sp = prefs(appCtx)
        val nextDismissed = (sp.getStringSet(KEY_DISMISSED_IDS, emptySet()) ?: emptySet()) + announcementId
        val nextHistory = _state.value.announcementHistory.map { rec ->
            if (rec.id == announcementId) rec.copy(dismissed = true) else rec
        }
        sp.edit()
            .putStringSet(KEY_DISMISSED_IDS, nextDismissed)
            .putString(KEY_HISTORY, json.encodeToString(nextHistory))
            .apply()

        val cachedFeed = sp.getString(KEY_CACHED_FEED, null)?.let {
            runCatching { json.decodeFromString<AppFeedResponseDto>(it) }.getOrNull()
        }
        _state.value = buildUiState(
            feed = cachedFeed,
            history = nextHistory,
            dismissedIds = nextDismissed,
            baseServerUrl = _state.value.baseServerUrl,
            lastFetchedMs = _state.value.lastFetchedMs,
            isLoading = false,
        )
    }

    fun recordAdImpression(serverUrl: String, adId: String) {
        synchronized(reportedImpressions) {
            if (!reportedImpressions.add(adId)) return
        }
        sendAdEventAsync(serverUrl, adId, "impression")
    }

    fun recordAdClick(serverUrl: String, adId: String) {
        sendAdEventAsync(serverUrl, adId, "click")
    }

    private fun sendAdEventAsync(serverUrl: String, adId: String, eventType: String) {
        val base = serverUrl.trim().trimEnd('/')
        if (base.isEmpty() || adId.isBlank()) return
        scope.launch {
            runCatching {
                val payload = json.encodeToString(AdEventPayload(adId = adId, eventType = eventType))
                val req = Request.Builder()
                    .url("$base/api/app-feed/ad-event")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().close()
            }
        }
    }

    @Serializable
    private data class AdEventPayload(
        @SerialName("ad_id") val adId: String,
        @SerialName("event_type") val eventType: String,
    )

    fun openExternalDestination(context: Context, rawUrl: String): Boolean {
        val clean = rawUrl.trim()
        val lower = clean.lowercase()
        if (!(lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("market://"))) {
            return false
        }
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clean)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun buildUiState(
        feed: AppFeedResponseDto?,
        history: List<StoredAnnouncementRecord>,
        dismissedIds: Set<String>,
        baseServerUrl: String,
        lastFetchedMs: Long,
        isLoading: Boolean,
    ): AppFeedUiState {
        val activeUnseen = feed?.announcements?.firstOrNull { it.id !in dismissedIds }
        val overrideUrl = feed?.serverUrl?.trim()?.trimEnd('/')
            ?.takeIf { it.startsWith("https://") }
            .orEmpty()
        return AppFeedUiState(
            isLoading = isLoading,
            advertiseText = feed?.advertiseText?.takeIf { it.isNotBlank() } ?: DEFAULT_ADVERTISE_TEXT,
            minSupportedVersionCode = feed?.minSupportedVersionCode ?: 0,
            serverUrlOverride = overrideUrl,
            activeAnnouncement = activeUnseen,
            announcementHistory = history,
            homeTopAd = feed?.ads?.homeTop,
            globalBottomAd = feed?.ads?.globalBottom,
            homeTopAdConfig = feed?.adConfigs?.homeTop ?: AppAdSlotConfigDto(admobFormat = "native"),
            globalBottomAdConfig = feed?.adConfigs?.globalBottom ?: AppAdSlotConfigDto(admobFormat = "anchored_adaptive"),
            baseServerUrl = baseServerUrl,
            lastFetchedMs = lastFetchedMs,
        )
    }

    private fun decodeHistory(raw: String?): List<StoredAnnouncementRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<StoredAnnouncementRecord>>(raw) }
            .getOrDefault(emptyList())
    }

    private fun mergeAnnouncementHistory(
        existing: List<StoredAnnouncementRecord>,
        incoming: List<AppAnnouncementDto>,
        dismissedIds: Set<String>,
        nowMs: Long,
    ): List<StoredAnnouncementRecord> {
        val byId = LinkedHashMap<String, StoredAnnouncementRecord>()
        for (ann in incoming) {
            val prev = existing.find { it.id == ann.id }
            byId[ann.id] = StoredAnnouncementRecord(
                id = ann.id,
                title = ann.title,
                message = ann.message,
                severity = ann.severity,
                actionLabel = ann.actionLabel,
                actionRoute = ann.actionRoute,
                receivedAtMs = prev?.receivedAtMs ?: nowMs,
                dismissed = (ann.id in dismissedIds) || (prev?.dismissed == true),
            )
        }
        for (item in existing) {
            if (item.id !in byId) {
                byId[item.id] = item
            }
        }
        return byId.values.take(MAX_HISTORY)
    }
}

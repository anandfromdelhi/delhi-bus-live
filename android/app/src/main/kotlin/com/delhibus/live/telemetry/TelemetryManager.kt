package com.delhibus.live.telemetry

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import com.delhibus.live.APP_PREFS_NAME
import com.delhibus.live.KEY_APP_LANGUAGE
import com.delhibus.live.network.DelhiBusApiClient
import com.delhibus.live.ui.corridor.DEFAULT_SERVER_URL
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val KEY_INSTALL_ID = "telemetry_install_id_v1"
private const val KEY_THEME_MODE = "theme_mode_v1"
private const val KEY_VIEW_MODE = "default_track_view_mode_v1"
private const val MAX_BREADCRUMBS = 25
private const val MAX_QUEUED_EVENTS = 200
private const val MAX_CRASH_FILES = 30
private const val NON_FATAL_DEDUP_MS = 60_000L

/**
 * Silent, privacy-safe usage, crash, and bug scanner.
 * Stores anonymous random install ID and queues reports locally for batched upload.
 */
object TelemetryManager {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialized = AtomicBoolean(false)
    private val flushing = AtomicBoolean(false)
    private val fileLock = Any()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var installId: String = ""

    @Volatile
    private var sessionId: String = UUID.randomUUID().toString().replace("-", "").take(16)

    @Volatile
    private var appVersion: String = "1.1"

    @Volatile
    private var versionCode: Int = 0

    @Volatile
    private var currentScreen: String = "STARTUP"

    @Volatile
    private var currentLanguage: String = "SYSTEM"

    @Volatile
    private var currentTheme: String = "SYSTEM"

    @Volatile
    private var currentViewMode: String = "ROAD"

    private val breadcrumbs = ArrayDeque<String>(MAX_BREADCRUMBS + 2)
    private val recentNonFatalMs = HashMap<String, Long>()

    fun init(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val app = context.applicationContext
        appContext = app

        runCatching {
            val prefs = app.getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE)
            val existingId = prefs.getString(KEY_INSTALL_ID, null)?.trim().orEmpty()
            installId = existingId.ifEmpty {
                val created = UUID.randomUUID().toString()
                prefs.edit().putString(KEY_INSTALL_ID, created).apply()
                created
            }
            currentLanguage = prefs.getString(KEY_APP_LANGUAGE, "SYSTEM") ?: "SYSTEM"
            currentTheme = prefs.getString(KEY_THEME_MODE, "SYSTEM") ?: "SYSTEM"
            currentViewMode = prefs.getString(KEY_VIEW_MODE, "ROAD") ?: "ROAD"

            val pkgInfo = app.packageManager.getPackageInfo(app.packageName, 0)
            appVersion = pkgInfo.versionName ?: "1.1"
            versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo).toInt()
        }

        installUncaughtExceptionHandler()
        addBreadcrumb("process_start")
    }

    fun installIdOrNull(): String? = installId.takeIf { it.isNotBlank() }

    fun updateProfileState(
        language: String? = null,
        themeMode: String? = null,
        viewMode: String? = null,
    ) {
        if (language != null) currentLanguage = language
        if (themeMode != null) currentTheme = themeMode
        if (viewMode != null) currentViewMode = viewMode
    }

    fun setCurrentScreen(screen: String) {
        val clean = screen.trim().take(48)
        if (clean.isEmpty() || clean == currentScreen) return
        currentScreen = clean
        trackEvent("screen_view", mapOf("screen" to clean))
    }

    fun addBreadcrumb(label: String) {
        val clean = label.trim().take(120)
        if (clean.isEmpty()) return
        synchronized(breadcrumbs) {
            if (breadcrumbs.size >= MAX_BREADCRUMBS) {
                breadcrumbs.removeFirst()
            }
            breadcrumbs.addLast(clean)
        }
    }

    fun trackEvent(eventName: String, properties: Map<String, String> = emptyMap()) {
        val ctx = appContext ?: return
        val id = installId
        if (id.isBlank()) return
        val cleanName = eventName.trim().take(64)
        if (cleanName.isEmpty()) return

        val crumbSummary = properties.entries.firstOrNull()?.let { "${it.key}=${it.value}" }
        addBreadcrumb(if (crumbSummary != null) "$cleanName:$crumbSummary" else cleanName)

        val dto = TelemetryEventDto(
            clientTsMs = System.currentTimeMillis(),
            sessionId = sessionId,
            eventName = cleanName,
            appLanguage = currentLanguage,
            properties = properties.entries
                .take(12)
                .associate { it.key.take(40) to it.value.take(120) },
        )
        ioScope.launch {
            appendQueuedEvent(ctx, dto)
        }
    }

    fun recordNonFatal(
        errorType: String,
        errorMessage: String,
        throwable: Throwable? = null,
        screen: String = currentScreen,
        contextMap: Map<String, String> = emptyMap(),
    ) {
        val ctx = appContext ?: return
        val cleanType = errorType.trim().take(120).ifEmpty { "NonFatalBug" }
        val dedupKey = "$cleanType|$screen"
        val now = System.currentTimeMillis()
        synchronized(recentNonFatalMs) {
            val prev = recentNonFatalMs[dedupKey]
            if (prev != null && now - prev < NON_FATAL_DEDUP_MS) return
            recentNonFatalMs[dedupKey] = now
        }
        addBreadcrumb("bug:$cleanType")
        val stack = throwable?.let { Log.getStackTraceString(it) }.orEmpty().take(12_000)
        val report = buildCrashDto(
            isFatal = false,
            errorType = cleanType,
            errorMessage = errorMessage,
            stackTrace = stack,
            screen = screen,
            contextMap = contextMap,
        )
        ioScope.launch {
            writeCrashFile(ctx, report)
        }
    }

    fun flushAsync(serverUrl: String = DEFAULT_SERVER_URL) {
        val ctx = appContext ?: return
        ioScope.launch {
            flushPendingBlocking(ctx, serverUrl)
        }
    }

    suspend fun flushPendingBlocking(
        context: Context,
        serverUrl: String = DEFAULT_SERVER_URL,
    ): Boolean {
        if (installId.isBlank()) init(context)
        if (installId.isBlank()) return false
        if (!flushing.compareAndSet(false, true)) return true

        return try {
            val (eventsToSend, eventLineCount) = readQueuedEvents(context, maxLines = 80)
            val crashPairs = readCrashFiles(context, maxFiles = 20)
            if (eventsToSend.isEmpty() && crashPairs.isEmpty()) {
                return true
            }

            val req = TelemetryBatchRequest(
                profile = TelemetryInstallProfileDto(
                    installId = installId,
                    appVersion = appVersion,
                    versionCode = versionCode,
                    osSdk = Build.VERSION.SDK_INT,
                    osRelease = Build.VERSION.RELEASE.orEmpty(),
                    deviceManufacturer = Build.MANUFACTURER.orEmpty(),
                    deviceModel = Build.MODEL.orEmpty(),
                    appLanguage = currentLanguage,
                    themeMode = currentTheme,
                    viewMode = currentViewMode,
                ),
                events = eventsToSend,
                crashes = crashPairs.map { it.second },
            )
            DelhiBusApiClient().uploadTelemetryBatch(serverUrl, req)

            consumeQueuedEvents(context, eventLineCount)
            crashPairs.forEach { (file, _) -> runCatching { file.delete() } }
            true
        } catch (_: Exception) {
            false
        } finally {
            flushing.set(false)
        }
    }

    fun hasPendingData(context: Context): Boolean {
        val dir = telemetryDir(context)
        val eventsFile = File(dir, "events.ndjson")
        if (eventsFile.exists() && eventsFile.length() > 0L) return true
        val crashes = crashesDir(context).listFiles()
        return crashes != null && crashes.isNotEmpty()
    }

    private fun installUncaughtExceptionHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val ctx = appContext
                if (ctx != null) {
                    val report = buildCrashDto(
                        isFatal = true,
                        errorType = throwable::class.java.name,
                        errorMessage = throwable.message.orEmpty(),
                        stackTrace = Log.getStackTraceString(throwable).take(12_000),
                        screen = currentScreen,
                        contextMap = mapOf(
                            "thread" to thread.name,
                            "view_mode" to currentViewMode,
                            "theme_mode" to currentTheme,
                        ),
                    )
                    writeCrashFile(ctx, report)
                }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun buildCrashDto(
        isFatal: Boolean,
        errorType: String,
        errorMessage: String,
        stackTrace: String,
        screen: String,
        contextMap: Map<String, String>,
    ): TelemetryCrashDto {
        val crumbsCopy = synchronized(breadcrumbs) { breadcrumbs.toList() }
        return TelemetryCrashDto(
            clientTsMs = System.currentTimeMillis(),
            appVersion = appVersion,
            versionCode = versionCode,
            osSdk = Build.VERSION.SDK_INT,
            osRelease = Build.VERSION.RELEASE.orEmpty(),
            deviceModel = "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}".trim(),
            appLanguage = currentLanguage,
            screen = screen,
            isFatal = isFatal,
            errorType = errorType.take(160),
            errorMessage = errorMessage.take(512),
            stackTrace = stackTrace.take(12_000),
            breadcrumbs = crumbsCopy,
            context = contextMap,
        )
    }

    private fun telemetryDir(context: Context): File =
        File(context.filesDir, "telemetry").apply { mkdirs() }

    private fun crashesDir(context: Context): File =
        File(telemetryDir(context), "crashes").apply { mkdirs() }

    private fun writeCrashFile(context: Context, crash: TelemetryCrashDto) {
        synchronized(fileLock) {
            runCatching {
                val dir = crashesDir(context)
                val existing = dir.listFiles()?.sortedBy { it.lastModified() }.orEmpty()
                if (existing.size >= MAX_CRASH_FILES) {
                    existing.take(existing.size - MAX_CRASH_FILES + 1).forEach { it.delete() }
                }
                val file = File(dir, "crash_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.json")
                file.writeText(json.encodeToString(crash))
            }
        }
    }

    private fun appendQueuedEvent(context: Context, event: TelemetryEventDto) {
        synchronized(fileLock) {
            runCatching {
                val file = File(telemetryDir(context), "events.ndjson")
                val existingLines = if (file.exists()) file.readLines() else emptyList()
                val kept = if (existingLines.size >= MAX_QUEUED_EVENTS) {
                    existingLines.takeLast(MAX_QUEUED_EVENTS - 1)
                } else {
                    existingLines
                }
                val encoded = json.encodeToString(event)
                file.writeText((kept + encoded).joinToString("\n", postfix = "\n"))
            }
        }
    }

    private fun readQueuedEvents(context: Context, maxLines: Int): Pair<List<TelemetryEventDto>, Int> {
        synchronized(fileLock) {
            val file = File(telemetryDir(context), "events.ndjson")
            if (!file.exists()) return emptyList<TelemetryEventDto>() to 0
            val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
            if (lines.isEmpty()) return emptyList<TelemetryEventDto>() to 0
            val slice = lines.take(maxLines)
            val parsed = slice.mapNotNull { line ->
                if (line.isBlank()) null
                else runCatching { json.decodeFromString<TelemetryEventDto>(line) }.getOrNull()
            }
            return parsed to slice.size
        }
    }

    private fun consumeQueuedEvents(context: Context, consumedCount: Int) {
        if (consumedCount <= 0) return
        synchronized(fileLock) {
            runCatching {
                val file = File(telemetryDir(context), "events.ndjson")
                if (!file.exists()) return
                val lines = file.readLines()
                if (consumedCount >= lines.size) {
                    file.delete()
                } else {
                    val remaining = lines.drop(consumedCount)
                    file.writeText(remaining.joinToString("\n", postfix = "\n"))
                }
            }
        }
    }

    private fun readCrashFiles(
        context: Context,
        maxFiles: Int,
    ): List<Pair<File, TelemetryCrashDto>> {
        synchronized(fileLock) {
            val files = crashesDir(context)
                .listFiles()
                ?.sortedBy { it.lastModified() }
                ?.take(maxFiles)
                .orEmpty()
            return files.mapNotNull { file ->
                val dto = runCatching {
                    json.decodeFromString<TelemetryCrashDto>(file.readText())
                }.getOrNull()
                if (dto == null) {
                    runCatching { file.delete() }
                    null
                } else {
                    file to dto
                }
            }
        }
    }
}

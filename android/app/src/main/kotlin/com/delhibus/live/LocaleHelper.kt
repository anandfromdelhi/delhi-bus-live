package com.delhibus.live

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import com.delhibus.live.model.AppLanguage
import java.util.Locale
import kotlin.math.roundToInt

internal const val APP_PREFS_NAME = "delhi_bus_prefs"
internal const val KEY_APP_LANGUAGE = "app_language_v1"

internal fun resolveSavedAppLanguage(context: Context): AppLanguage {
    val prefs = context.getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE)
    val raw = prefs.getString(KEY_APP_LANGUAGE, null) ?: return AppLanguage.SYSTEM
    return runCatching { AppLanguage.valueOf(raw) }.getOrDefault(AppLanguage.SYSTEM)
}

internal fun Context.localizedFor(language: AppLanguage = resolveSavedAppLanguage(this)): Context {
    val targetLocale = when (language) {
        AppLanguage.SYSTEM -> return this
        AppLanguage.ENGLISH -> Locale.ENGLISH
        AppLanguage.HINDI -> Locale.forLanguageTag("hi")
    }
    val currentLocale = resources.configuration.locales[0]
    if (currentLocale?.language == targetLocale.language) return this
    val config = Configuration(resources.configuration)
    config.setLocale(targetLocale)
    val localizedResources = createConfigurationContext(config).resources
    return LocalizedContextWrapper(this, localizedResources)
}

/**
 * Wraps [base] so Android Activity/View callers still find the original ContextWrapper chain
 * (Activity, Theme, WindowToken, ActivityResultRegistryOwner) while reading [localizedRes].
 */
internal class LocalizedContextWrapper(
    base: Context,
    private val localizedRes: Resources,
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedRes

    override fun getAssets(): AssetManager = localizedRes.assets
}

internal fun Context.currentLanguageTag(): String {
    return resources.configuration.locales[0]?.language ?: "en"
}

internal fun localizedTowardsLabel(context: Context, rawLabel: String): String {
    val trimmed = rawLabel.trim()
    if (trimmed.isBlank()) return ""
    return if (trimmed.startsWith("Towards ", ignoreCase = true)) {
        context.getString(R.string.prefix_towards, trimmed.substring(8).trim())
    } else {
        trimmed
    }
}

internal fun localizedRoadLabel(context: Context, rawLabel: String): String {
    val trimmed = rawLabel.trim()
    if (trimmed.isBlank()) return ""
    return when {
        trimmed.startsWith("via ", ignoreCase = true) ->
            context.getString(R.string.prefix_via, trimmed.substring(4).trim())
        trimmed.startsWith("Originates here", ignoreCase = true) -> {
            val rest = trimmed.removePrefix("Originates here").trim()
            if (rest.isNotEmpty()) "${context.getString(R.string.originates_here)} $rest"
            else context.getString(R.string.originates_here)
        }
        else -> trimmed
    }
}

internal fun localizedBusTypeLabel(context: Context, busType: String, fallbackRaw: String): String {
    return when (busType) {
        "blue_electric" -> context.getString(R.string.bus_type_blue_electric)
        "green_devi" -> context.getString(R.string.bus_type_green_devi)
        "orange_cluster" -> context.getString(R.string.bus_type_orange_cluster)
        "green_dtc" -> context.getString(R.string.bus_type_green_dtc)
        else -> fallbackRaw.ifBlank { context.getString(R.string.bus_type_delhi) }
    }
}

internal fun localizedFuelLabel(context: Context, fuelType: String): String {
    return when {
        fuelType.equals("Electric", ignoreCase = true) -> context.getString(R.string.fuel_electric)
        fuelType.equals("CNG", ignoreCase = true) -> context.getString(R.string.fuel_cng)
        else -> fuelType
    }
}

internal fun localizedFormatDistance(context: Context, meters: Double): String {
    val safeM = meters.coerceAtLeast(0.0)
    return if (safeM < 1000.0) {
        context.getString(R.string.fmt_meters, safeM.roundToInt())
    } else {
        context.getString(R.string.fmt_km, safeM / 1000.0)
    }
}

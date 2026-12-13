package com.cityzip.live.ui.journey

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

enum class RideHailingProvider(
    val packageName: String,
    val playStoreUrl: String,
) {
    RAPIDO(
        packageName = "com.rapido.passenger",
        playStoreUrl = "https://play.google.com/store/apps/details?id=com.rapido.passenger",
    ),
    UBER(
        packageName = "com.ubercab",
        playStoreUrl = "https://play.google.com/store/apps/details?id=com.ubercab",
    ),
    OLA(
        packageName = "com.olacabs.customer",
        playStoreUrl = "https://play.google.com/store/apps/details?id=com.olacabs.customer",
    ),
}

object RideHailingLauncher {

    fun buildUberPickupUri(lat: Double, lon: Double, label: String): Uri {
        val builder = Uri.parse("https://m.uber.com/ul/").buildUpon()
            .appendQueryParameter("action", "setPickup")
        if (lat != 0.0 || lon != 0.0) {
            builder.appendQueryParameter("pickup[latitude]", lat.toString())
            builder.appendQueryParameter("pickup[longitude]", lon.toString())
        }
        if (label.isNotBlank()) {
            builder.appendQueryParameter("pickup[nickname]", label)
        }
        return builder.build()
    }

    fun buildOlaPickupUri(lat: Double, lon: Double): Uri {
        val builder = Uri.parse("olacabs://app/launch").buildUpon()
            .appendQueryParameter("landing_page", "bk")
        if (lat != 0.0 || lon != 0.0) {
            builder.appendQueryParameter("lat", lat.toString())
            builder.appendQueryParameter("lng", lon.toString())
        }
        return builder.build()
    }

    fun buildRapidoPickupUri(lat: Double, lon: Double, label: String): Uri {
        val builder = Uri.parse("rapido://app").buildUpon()
        if (lat != 0.0 || lon != 0.0) {
            builder.appendQueryParameter("pickup_lat", lat.toString())
            builder.appendQueryParameter("pickup_lng", lon.toString())
        }
        if (label.isNotBlank()) {
            builder.appendQueryParameter("pickup_name", label)
        }
        return builder.build()
    }

    fun buildMapsLocationUri(lat: Double, lon: Double, label: String): Uri {
        val encoded = Uri.encode(label.ifBlank { "Exit Gate" })
        return Uri.parse("geo:$lat,$lon?q=$lat,$lon($encoded)")
    }

    fun launchRideHailing(
        context: Context,
        provider: RideHailingProvider,
        lat: Double,
        lon: Double,
        pickupLabel: String,
    ) {
        val installed = isPackageInstalled(context, provider.packageName)
        val primaryUri = when (provider) {
            RideHailingProvider.UBER -> buildUberPickupUri(lat, lon, pickupLabel)
            RideHailingProvider.OLA -> buildOlaPickupUri(lat, lon)
            RideHailingProvider.RAPIDO -> buildRapidoPickupUri(lat, lon, pickupLabel)
        }

        if (installed) {
            val appIntent = Intent(Intent.ACTION_VIEW, primaryUri).apply {
                setPackage(provider.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStart(context, appIntent)) return

            // Some app versions only handle launcher intent if deep-link scheme isn't matched
            val launchIntent = context.packageManager.getLaunchIntentForPackage(provider.packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null && tryStart(context, launchIntent)) return
        }

        if (provider == RideHailingProvider.UBER) {
            val webIntent = Intent(Intent.ACTION_VIEW, primaryUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (tryStart(context, webIntent)) return
        }

        val storeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(provider.playStoreUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        tryStart(context, storeIntent)
    }

    fun openInMaps(context: Context, lat: Double, lon: Double, label: String) {
        if (lat == 0.0 && lon == 0.0) return
        val geoIntent = Intent(Intent.ACTION_VIEW, buildMapsLocationUri(lat, lon, label)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, geoIntent)) return

        val webUri = Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lon")
        tryStart(context, Intent(Intent.ACTION_VIEW, webUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun isPackageInstalled(context: Context, pkg: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(pkg, 0)
            }
            true
        }.getOrDefault(false)
    }

    private fun tryStart(context: Context, intent: Intent): Boolean {
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

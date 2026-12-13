package com.cityzip.live.ui.corridor

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cityzip.live.R
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

private const val TAG = "DelhiNcrMapConfig"

/**
 * Bounding box covering Delhi + Gurgaon + Manesar + Faridabad + Noida +
 * Greater Noida + Ghaziabad + Bahadurgarh + Narela, preventing users from
 * panning/zooming into other states/cities and wasting tile data.
 */
internal const val DELHI_NCR_LAT_SOUTH = 28.32
internal const val DELHI_NCR_LAT_NORTH = 28.95
internal const val DELHI_NCR_LON_WEST = 76.80
internal const val DELHI_NCR_LON_EAST = 77.58

internal const val DELHI_NCR_MIN_ZOOM = 9.8
internal const val DELHI_NCR_MAX_ZOOM = 17.5

internal const val DELHI_NCR_OFFLINE_MIN_ZOOM = 9.8
internal const val DELHI_NCR_OFFLINE_MAX_ZOOM = 12.0

internal const val MAP_AMBIENT_CACHE_MAX_BYTES = 150L * 1024L * 1024L

internal val DELHI_NCR_BOUNDS: LatLngBounds = LatLngBounds.from(
    DELHI_NCR_LAT_NORTH,
    DELHI_NCR_LON_EAST,
    DELHI_NCR_LAT_SOUTH,
    DELHI_NCR_LON_WEST,
)

/** Returns true when [lat]/[lon] falls inside the Delhi-NCR map bounding box. */
internal fun isInsideDelhiNcr(lat: Double, lon: Double): Boolean =
    lat in DELHI_NCR_LAT_SOUTH..DELHI_NCR_LAT_NORTH &&
        lon in DELHI_NCR_LON_WEST..DELHI_NCR_LON_EAST

/** Clamps a coordinate pair into the Delhi-NCR bounding box for camera framing. */
internal fun clampToDelhiNcr(lat: Double, lon: Double): Pair<Double, Double> =
    lat.coerceIn(DELHI_NCR_LAT_SOUTH, DELHI_NCR_LAT_NORTH) to
        lon.coerceIn(DELHI_NCR_LON_WEST, DELHI_NCR_LON_EAST)

/** Clamps a coordinate pair into a MapLibre [LatLng] inside [DELHI_NCR_BOUNDS]. */
internal fun clampLatLngToDelhiNcr(lat: Double, lon: Double): LatLng {
    val (clampedLat, clampedLon) = clampToDelhiNcr(lat, lon)
    return LatLng(clampedLat, clampedLon)
}

/**
 * Restricts camera pan/zoom to Delhi-NCR and disables speculative off-screen
 * tile prefetching so only visible Delhi-NCR tiles consume data.
 */
internal fun configureDelhiNcrMap(map: MapLibreMap) {
    map.setLatLngBoundsForCameraTarget(DELHI_NCR_BOUNDS)
    map.setMinZoomPreference(DELHI_NCR_MIN_ZOOM)
    map.setMaxZoomPreference(DELHI_NCR_MAX_ZOOM)
    map.setTileCacheEnabled(true)
    map.setPrefetchZoomDelta(0)
    map.uiSettings.isAttributionEnabled = false
    map.uiSettings.isLogoEnabled = false
}

@Composable
internal fun MapAttributionBadge(
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.map_by_openfreemap),
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

/**
 * Persists Delhi-NCR map tiles in MapLibre's internal phone storage cache
 * (`mbgl-offline.db`):
 * 1. Expands the ambient disk cache to 150 MB so viewed street tiles stay cached.
 * 2. Caches a compact Delhi-NCR overview offline region (z9.8..12.0) per style
 *    so subsequent map opens load immediately from phone storage.
 */
internal object DelhiNcrMapCache {
    private const val REGION_TAG_PREFIX = "delhi_ncr_v1|"

    private val ambientConfigured = AtomicBoolean(false)
    private val activeOrCheckedStyles = HashSet<String>()

    /**
     * Expands MapLibre's ambient disk cache to 150 MB so viewed street tiles
     * remain cached locally without triggering bulk offline region downloads.
     */
    fun configureAmbientCache(context: Context) {
        if (!ambientConfigured.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        MapLibre.getInstance(appContext)
        val offlineManager = OfflineManager.getInstance(appContext)
        offlineManager.setMaximumAmbientCacheSize(
            MAP_AMBIENT_CACHE_MAX_BYTES,
            object : OfflineManager.FileSourceCallback {
                override fun onSuccess() {
                    Log.d(TAG, "Ambient map cache configured to $MAP_AMBIENT_CACHE_MAX_BYTES bytes")
                }

                override fun onError(message: String) {
                    Log.w(TAG, "Failed to resize ambient map cache: $message")
                }
            },
        )
    }

    fun ensureCached(
        context: Context,
        styleUrl: String,
        pixelRatio: Float,
    ) {
        val appContext = context.applicationContext
        MapLibre.getInstance(appContext)
        val offlineManager = OfflineManager.getInstance(appContext)

        configureAmbientCache(appContext)

        synchronized(activeOrCheckedStyles) {
            if (!activeOrCheckedStyles.add(styleUrl)) return
        }

        val regionKey = "$REGION_TAG_PREFIX$styleUrl"
        offlineManager.listOfflineRegions(
            object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) {
                    val existing = offlineRegions?.firstOrNull { region ->
                        decodeRegionKey(region.metadata) == regionKey
                    }
                    if (existing != null) {
                        resumeIfIncomplete(existing)
                    } else {
                        createAndDownloadRegion(
                            offlineManager = offlineManager,
                            styleUrl = styleUrl,
                            regionKey = regionKey,
                            pixelRatio = pixelRatio,
                        )
                    }
                }

                override fun onError(error: String) {
                    Log.w(TAG, "listOfflineRegions failed: $error")
                    synchronized(activeOrCheckedStyles) {
                        activeOrCheckedStyles.remove(styleUrl)
                    }
                }
            },
        )
    }

    private fun decodeRegionKey(metadata: ByteArray?): String? {
        if (metadata == null || metadata.isEmpty()) return null
        return runCatching { String(metadata, StandardCharsets.UTF_8) }.getOrNull()
    }

    private fun resumeIfIncomplete(region: OfflineRegion) {
        region.getStatus(
            object : OfflineRegion.OfflineRegionStatusCallback {
                override fun onStatus(status: OfflineRegionStatus?) {
                    if (status == null || status.isComplete) return
                    attachCompletionObserver(region)
                    region.setDownloadState(OfflineRegion.STATE_ACTIVE)
                }

                override fun onError(error: String?) {
                    Log.w(TAG, "getStatus failed for cached Delhi-NCR region: $error")
                }
            },
        )
    }

    private fun createAndDownloadRegion(
        offlineManager: OfflineManager,
        styleUrl: String,
        regionKey: String,
        pixelRatio: Float,
    ) {
        val definition = OfflineTilePyramidRegionDefinition(
            styleUrl,
            DELHI_NCR_BOUNDS,
            DELHI_NCR_OFFLINE_MIN_ZOOM,
            DELHI_NCR_OFFLINE_MAX_ZOOM,
            pixelRatio.coerceIn(1.0f, 2.0f),
            false,
        )
        val metadata = regionKey.toByteArray(StandardCharsets.UTF_8)
        offlineManager.createOfflineRegion(
            definition,
            metadata,
            object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    attachCompletionObserver(offlineRegion)
                    offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                }

                override fun onError(error: String) {
                    Log.w(TAG, "createOfflineRegion failed for $styleUrl: $error")
                    synchronized(activeOrCheckedStyles) {
                        activeOrCheckedStyles.remove(styleUrl)
                    }
                }
            },
        )
    }

    private fun attachCompletionObserver(region: OfflineRegion) {
        region.setObserver(
            object : OfflineRegion.OfflineRegionObserver {
                override fun onStatusChanged(status: OfflineRegionStatus) {
                    if (status.isComplete) {
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        region.setObserver(null)
                    }
                }

                override fun onError(error: OfflineRegionError) {
                    Log.w(TAG, "Offline region cache error (${error.reason}): ${error.message}")
                    if (error.reason != OfflineRegionError.REASON_CONNECTION) {
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    }
                }

                override fun mapboxTileCountLimitExceeded(limit: Long) {
                    Log.w(TAG, "Offline tile limit exceeded: $limit")
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                }
            },
        )
    }
}

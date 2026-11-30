package com.delhibus.live.network

import com.delhibus.live.model.BusDetailsResponse
import com.delhibus.live.model.CorridorsResponse
import com.delhibus.live.model.NearbyStopsResponse
import com.delhibus.live.model.ReachableStopsResponse
import com.delhibus.live.model.StopSearchResponse
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

class DelhiBusApiClient {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(70, TimeUnit.SECONDS)
        .build()

    suspend fun searchStops(
        baseUrl: String,
        query: String,
        limit: Int = 20,
        originStopId: String? = null,
    ): StopSearchResponse {
        val url = buildUrl(baseUrl, "api/stops/search") {
            addQueryParameter("q", query)
            addQueryParameter("limit", limit.toString())
            if (!originStopId.isNullOrBlank()) {
                addQueryParameter("origin_stop_id", originStopId)
            }
        }
        return executeGet(url)
    }

    suspend fun reachableStops(
        baseUrl: String,
        originStopId: String,
        limit: Int = 50,
    ): ReachableStopsResponse {
        val url = buildUrl(baseUrl, "api/stops/reachable") {
            addQueryParameter("origin_stop_id", originStopId)
            addQueryParameter("limit", limit.toString())
        }
        return executeGet(url)
    }

    suspend fun nearbyStops(
        baseUrl: String,
        lat: Double,
        lon: Double,
        radiusM: Double = 5000.0,
        limit: Int = 45,
    ): NearbyStopsResponse {
        val url = buildUrl(baseUrl, "api/stops/nearby") {
            addQueryParameter("lat", lat.toString())
            addQueryParameter("lon", lon.toString())
            addQueryParameter("radius_m", radiusM.toString())
            addQueryParameter("limit", limit.toString())
        }
        return executeGet(url)
    }

    suspend fun getCorridors(
        baseUrl: String,
        destQuery: String,
        originStopId: String?,
        lat: Double?,
        lon: Double?,
        maxKm: Float,
    ): CorridorsResponse {
        val url = buildUrl(baseUrl, "api/corridors") {
            addQueryParameter("dest_q", destQuery)
            addQueryParameter("max_km", maxKm.toString())
            if (!originStopId.isNullOrBlank()) {
                addQueryParameter("origin_stop_id", originStopId)
            } else if (lat != null && lon != null) {
                addQueryParameter("lat", lat.toString())
                addQueryParameter("lon", lon.toString())
            }
        }
        return executeGet(url)
    }

    suspend fun getBusDetails(
        baseUrl: String,
        routeId: String,
        vehicleId: String?,
        originStopId: String?,
        destQuery: String?,
    ): BusDetailsResponse {
        val url = buildUrl(baseUrl, "api/bus-details") {
            addQueryParameter("route_id", routeId)
            if (!vehicleId.isNullOrBlank()) addQueryParameter("vehicle_id", vehicleId)
            if (!originStopId.isNullOrBlank()) addQueryParameter("origin_stop_id", originStopId)
            if (!destQuery.isNullOrBlank()) addQueryParameter("dest_q", destQuery)
        }
        return executeGet(url)
    }

    private inline fun buildUrl(
        baseUrl: String,
        path: String,
        block: okhttp3.HttpUrl.Builder.() -> Unit,
    ): String {
        val normalized = baseUrl.trim().trimEnd('/')
        val parsed = normalized.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid server URL: $baseUrl")
        return parsed.newBuilder()
            .addPathSegments(path)
            .apply(block)
            .build()
            .toString()
    }

    private suspend inline fun <reified T> executeGet(url: String): T = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${bodyStr.ifBlank { resp.message }}")
            }
            json.decodeFromString<T>(bodyStr)
        }
    }
}

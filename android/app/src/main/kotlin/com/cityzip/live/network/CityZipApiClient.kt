package com.cityzip.live.network

import com.cityzip.live.model.AppFeedbackQuotaResponse
import com.cityzip.live.model.AppFeedbackSubmitRequest
import com.cityzip.live.model.AppFeedbackSubmitResponse
import com.cityzip.live.model.BusDetailsResponse
import com.cityzip.live.model.CellTowerByStopsResponse
import com.cityzip.live.model.CellTowerSyncDto
import com.cityzip.live.model.CellTowerUploadRequest
import com.cityzip.live.model.CellTowerUploadResponse
import com.cityzip.live.model.CorridorsResponse
import com.cityzip.live.model.InterchangeSuggestResponse
import com.cityzip.live.model.JourneyPolylinePointDto
import com.cityzip.live.model.JourneyRouteOptionDto
import com.cityzip.live.model.JourneyRouteResponse
import com.cityzip.live.model.JourneyStopDto
import com.cityzip.live.model.MetroJourneyResponse
import com.cityzip.live.model.MetroNearbyStationsResponse
import com.cityzip.live.model.MetroNetworkResponse
import com.cityzip.live.model.MetroObservationSyncDto
import com.cityzip.live.model.MetroObservationUploadRequest
import com.cityzip.live.model.MetroSchematicResponse
import com.cityzip.live.model.MetroStationDetailsResponse
import com.cityzip.live.model.MetroStationSearchResponse
import com.cityzip.live.model.NearbyBusesResponse
import com.cityzip.live.model.NearbyStopsResponse
import com.cityzip.live.model.PlaceSearchResponse
import com.cityzip.live.model.PushTokenRegisterRequest
import com.cityzip.live.model.ReachableStopsResponse
import com.cityzip.live.model.RouteSearchResponse
import com.cityzip.live.model.ScheduledBusAlertCreateRequest
import com.cityzip.live.model.ScheduledBusAlertCreateResponse
import com.cityzip.live.model.ScheduledBusAlertDismissRequest
import com.cityzip.live.model.ScheduledBusAlertToggleRequest
import com.cityzip.live.model.ScheduledBusAlertsResponse
import com.cityzip.live.model.SimpleOkResponse
import com.cityzip.live.model.StopEndContextResponse
import com.cityzip.live.model.StopSearchResponse
import com.cityzip.live.telemetry.TelemetryBatchRequest
import com.cityzip.live.telemetry.TelemetryBatchResponse
import com.cityzip.live.telemetry.TelemetryManager
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class CityZipApiClient {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Volatile
    var adaptivePollIntervalMs: Long = 8_000L
        private set

    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(5, 30, TimeUnit.SECONDS))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun ping(baseUrl: String): Boolean = withContext(Dispatchers.IO) {
        val url = buildUrl(baseUrl, "ping") {}
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { resp ->
            resp.isSuccessful
        }
    }

    suspend fun registerPushToken(
        baseUrl: String,
        userId: String,
        fcmToken: String,
    ): SimpleOkResponse {
        val url = buildUrl(baseUrl, "api/push-token") {}
        val bodyJson = json.encodeToString(PushTokenRegisterRequest(userId = userId, fcmToken = fcmToken))
        return executePost(url, bodyJson, reportErrors = false)
    }

    suspend fun getBusAlerts(
        baseUrl: String,
        userId: String,
    ): ScheduledBusAlertsResponse {
        val url = buildUrl(baseUrl, "api/bus-alerts") {
            addQueryParameter("user_id", userId)
        }
        return executeGet(url)
    }

    suspend fun createBusAlert(
        baseUrl: String,
        request: ScheduledBusAlertCreateRequest,
    ): ScheduledBusAlertCreateResponse {
        val url = buildUrl(baseUrl, "api/bus-alerts") {}
        return executePost(url, json.encodeToString(request))
    }

    suspend fun getAppFeedbackQuota(
        baseUrl: String,
        userId: String,
    ): AppFeedbackQuotaResponse {
        val url = buildUrl(baseUrl, "api/app-feedback/quota") {
            addQueryParameter("user_id", userId)
        }
        return executeGet(url)
    }

    suspend fun submitAppFeedback(
        baseUrl: String,
        request: AppFeedbackSubmitRequest,
    ): AppFeedbackSubmitResponse {
        val url = buildUrl(baseUrl, "api/app-feedback") {}
        return executePost(url, json.encodeToString(request), reportErrors = false)
    }

    suspend fun toggleBusAlert(
        baseUrl: String,
        alertId: Long,
        userId: String,
        isActive: Boolean,
    ): SimpleOkResponse {
        val url = buildUrl(baseUrl, "api/bus-alerts/$alertId") {}
        val bodyJson = json.encodeToString(ScheduledBusAlertToggleRequest(userId = userId, isActive = isActive))
        return executeMethod(url, "PATCH", bodyJson)
    }

    suspend fun dismissBusAlertToday(
        baseUrl: String,
        alertId: Long,
        userId: String = "",
    ): SimpleOkResponse {
        val url = buildUrl(baseUrl, "api/bus-alerts/$alertId/dismiss-today") {}
        val bodyJson = json.encodeToString(ScheduledBusAlertDismissRequest(userId = userId))
        return executePost(url, bodyJson, reportErrors = false)
    }

    suspend fun deleteBusAlert(
        baseUrl: String,
        alertId: Long,
        userId: String,
    ): SimpleOkResponse {
        val url = buildUrl(baseUrl, "api/bus-alerts/$alertId") {
            addQueryParameter("user_id", userId)
        }
        return executeMethod(url, "DELETE", null)
    }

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
        reportErrors: Boolean = true,
    ): NearbyStopsResponse {
        val url = buildUrl(baseUrl, "api/stops/nearby") {
            addQueryParameter("lat", lat.toString())
            addQueryParameter("lon", lon.toString())
            addQueryParameter("radius_m", radiusM.toString())
            addQueryParameter("limit", limit.toString())
        }
        return executeGet(url, reportErrors = reportErrors)
    }

    suspend fun suggestInterchanges(
        baseUrl: String,
        originStopId: String,
        destQuery: String,
        destStopId: String? = null,
        limit: Int = 4,
    ): InterchangeSuggestResponse {
        val url = buildUrl(baseUrl, "api/interchanges/suggest") {
            addQueryParameter("origin_stop_id", originStopId)
            addQueryParameter("dest_q", destQuery)
            if (!destStopId.isNullOrBlank()) {
                addQueryParameter("dest_stop_id", destStopId)
            }
            addQueryParameter("limit", limit.toString())
        }
        return executeGet(url)
    }

    suspend fun searchPlaces(
        baseUrl: String,
        query: String,
        mode: String = "all",
        limit: Int = 15,
        photon: Boolean = true,
    ): PlaceSearchResponse {
        val url = buildUrl(baseUrl, "api/places/search") {
            addQueryParameter("q", query)
            addQueryParameter("mode", mode)
            addQueryParameter("limit", limit.toString())
            addQueryParameter("photon", photon.toString())
        }
        return executeGet(url, reportErrors = false)
    }

    suspend fun getCorridors(
        baseUrl: String,
        destQuery: String,
        originStopId: String?,
        lat: Double?,
        lon: Double?,
        maxKm: Float,
        viaStopId: String? = null,
        destLat: Double? = null,
        destLon: Double? = null,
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
            if (destLat != null && destLon != null) {
                addQueryParameter("dest_lat", destLat.toString())
                addQueryParameter("dest_lon", destLon.toString())
            }
            if (!viaStopId.isNullOrBlank()) {
                addQueryParameter("via_stop_id", viaStopId)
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

    suspend fun getJourneyRoute(
        baseUrl: String,
        originStopId: String,
        destQuery: String,
        destStopId: String? = null,
        routeIds: List<String> = emptyList(),
    ): JourneyRouteResponse {
        val url = buildUrl(baseUrl, "api/journey-route") {
            addQueryParameter("origin_stop_id", originStopId)
            addQueryParameter("dest_q", destQuery)
            if (!destStopId.isNullOrBlank()) {
                addQueryParameter("dest_stop_id", destStopId)
            }
            if (routeIds.isNotEmpty()) {
                addQueryParameter("route_ids", routeIds.joinToString(","))
            }
        }
        return try {
            executeGet(url)
        } catch (e: IOException) {
            // Fallback for servers that do not yet expose /api/journey-route
            if (e.message?.startsWith("HTTP 404") == true && routeIds.isNotEmpty()) {
                buildJourneyFallbackFromBusDetails(
                    baseUrl = baseUrl,
                    originStopId = originStopId,
                    destQuery = destQuery,
                    routeIds = routeIds,
                )
            } else {
                throw e
            }
        }
    }

    private suspend fun buildJourneyFallbackFromBusDetails(
        baseUrl: String,
        originStopId: String,
        destQuery: String,
        routeIds: List<String>,
    ): JourneyRouteResponse {
        val options = mutableListOf<JourneyRouteOptionDto>()
        for (rid in routeIds.take(3)) {
            val details = runCatching {
                getBusDetails(
                    baseUrl = baseUrl,
                    routeId = rid,
                    vehicleId = null,
                    originStopId = originStopId,
                    destQuery = destQuery,
                )
            }.getOrNull() ?: continue
            val stops = details.stops
            val oi = stops.indexOfFirst { it.isOriginStop || it.stopId == originStopId }
            val di = stops.indexOfFirst { it.isDestinationStop }
            if (oi >= 0 && di > oi) {
                val baseKm = stops[oi].distanceFromStartKm
                val journeyStops = stops.subList(oi, di + 1).mapIndexed { idx, s ->
                    JourneyStopDto(
                        stopId = s.stopId,
                        name = s.name,
                        sequence = idx + 1,
                        distanceFromOriginM = ((s.distanceFromStartKm - baseKm) * 1000.0).coerceAtLeast(0.0),
                    )
                }
                val totalM = journeyStops.lastOrNull()?.distanceFromOriginM ?: 0.0
                options.add(
                    JourneyRouteOptionDto(
                        routeId = details.routeId,
                        routeNumber = details.routeNumber,
                        headsign = details.headsign,
                        totalDistanceM = totalM,
                        stops = journeyStops,
                        polyline = emptyList<JourneyPolylinePointDto>(),
                    )
                )
            }
        }
        return JourneyRouteResponse(
            error = if (options.isEmpty()) "Could not load downstream stops for journey." else null,
            originStopId = originStopId,
            destinationQuery = destQuery,
            routes = options,
        )
    }

    suspend fun uploadCellTowers(
        baseUrl: String,
        records: List<CellTowerSyncDto>,
    ): CellTowerUploadResponse {
        val url = buildUrl(baseUrl, "api/cell-towers/upload") {}
        val bodyJson = json.encodeToString(CellTowerUploadRequest(records = records))
        return executePost(url, bodyJson)
    }

    suspend fun uploadMetroObservations(
        baseUrl: String,
        observations: List<MetroObservationSyncDto>,
    ): CellTowerUploadResponse {
        val url = buildUrl(baseUrl, "api/metro/observations/upload") {}
        val bodyJson = json.encodeToString(MetroObservationUploadRequest(observations = observations))
        return executePost(url, bodyJson)
    }

    suspend fun fetchCellTowersByStops(
        baseUrl: String,
        stopIds: List<String>,
        limit: Int = 250,
    ): CellTowerByStopsResponse {
        val clean = stopIds.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(120)
        if (clean.isEmpty()) return CellTowerByStopsResponse()
        val url = buildUrl(baseUrl, "api/cell-towers/by-stops") {
            addQueryParameter("stop_ids", clean.joinToString(","))
            addQueryParameter("limit", limit.toString())
        }
        return executeGet(url)
    }

    suspend fun getMetroNetwork(baseUrl: String): MetroNetworkResponse {
        val url = buildUrl(baseUrl, "api/metro/network") {}
        return executeGet(url)
    }

    suspend fun getMetroSchematic(baseUrl: String): MetroSchematicResponse {
        val url = buildUrl(baseUrl, "api/metro/schematic") {}
        return executeGet(url)
    }

    suspend fun getMetroStationDetails(baseUrl: String, stopId: String): MetroStationDetailsResponse {
        val url = buildUrl(baseUrl, "api/metro/stations/$stopId") {}
        return executeGet(url)
    }

    suspend fun searchMetroStations(
        baseUrl: String,
        query: String,
        limit: Int = 20,
    ): MetroStationSearchResponse {
        val url = buildUrl(baseUrl, "api/metro/stations/search") {
            addQueryParameter("q", query)
            addQueryParameter("limit", limit.toString())
        }
        return executeGet(url)
    }

    suspend fun getNearbyMetroStations(
        baseUrl: String,
        lat: Double,
        lon: Double,
        radiusM: Int = 2500,
        limit: Int = 5,
    ): MetroNearbyStationsResponse {
        val url = buildUrl(baseUrl, "api/metro/stations/nearby") {
            addQueryParameter("lat", lat.toString())
            addQueryParameter("lon", lon.toString())
            addQueryParameter("radius_m", radiusM.toString())
            addQueryParameter("limit", limit.toString())
        }
        return executeGet(url)
    }

    suspend fun planMetroJourney(
        baseUrl: String,
        fromStationId: String? = null,
        toStationId: String? = null,
        fromLat: Double? = null,
        fromLon: Double? = null,
        fromLabel: String = "",
        toLat: Double? = null,
        toLon: Double? = null,
        toLabel: String = "",
    ): MetroJourneyResponse {
        val url = buildUrl(baseUrl, "api/metro/journey") {
            if (!fromStationId.isNullOrBlank()) {
                addQueryParameter("from_station_id", fromStationId)
            } else if (fromLat != null && fromLon != null) {
                addQueryParameter("from_lat", fromLat.toString())
                addQueryParameter("from_lon", fromLon.toString())
                if (fromLabel.isNotBlank()) addQueryParameter("from_label", fromLabel)
            }
            if (!toStationId.isNullOrBlank()) {
                addQueryParameter("to_station_id", toStationId)
            } else if (toLat != null && toLon != null) {
                addQueryParameter("to_lat", toLat.toString())
                addQueryParameter("to_lon", toLon.toString())
                if (toLabel.isNotBlank()) addQueryParameter("to_label", toLabel)
            }
        }
        return executeGet(url)
    }

    suspend fun getStopEndContext(
        baseUrl: String,
        stopId: String? = null,
        lat: Double? = null,
        lon: Double? = null,
    ): StopEndContextResponse {
        val url = buildUrl(baseUrl, "api/stops/end-context") {
            if (!stopId.isNullOrBlank() && !stopId.startsWith("q_")) {
                addQueryParameter("stop_id", stopId)
            }
            if (lat != null && lon != null && !(lat == 0.0 && lon == 0.0)) {
                addQueryParameter("lat", lat.toString())
                addQueryParameter("lon", lon.toString())
            }
        }
        return executeGet(url)
    }

    suspend fun getNearbyBuses(
        baseUrl: String,
        lat: Double,
        lon: Double,
        radiusM: Int = 1000,
        limit: Int = 45,
    ): NearbyBusesResponse {
        val url = buildUrl(baseUrl, "api/buses/nearby") {
            addQueryParameter("lat", lat.toString())
            addQueryParameter("lon", lon.toString())
            addQueryParameter("radius_m", radiusM.toString())
            addQueryParameter("limit", limit.toString())
        }
        return executeGet(url)
    }

    suspend fun searchRoutes(
        baseUrl: String,
        query: String,
        limit: Int = 30,
    ): RouteSearchResponse {
        val url = buildUrl(baseUrl, "api/routes/search") {
            addQueryParameter("q", query)
            addQueryParameter("limit", limit.toString())
        }
        return executeGet(url)
    }

    suspend fun uploadTelemetryBatch(
        baseUrl: String,
        batch: TelemetryBatchRequest,
    ): TelemetryBatchResponse {
        val url = buildUrl(baseUrl, "api/telemetry/batch") {}
        val bodyJson = json.encodeToString(batch)
        return executePost(url, bodyJson, reportErrors = false)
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

    private suspend inline fun <reified T> executeGet(
        url: String,
        reportErrors: Boolean = true,
    ): T = withContext(Dispatchers.IO) {
        val reqBuilder = Request.Builder().url(url).get()
        TelemetryManager.installIdOrNull()?.let { id ->
            reqBuilder.header("X-Install-Id", id)
        }
        val req = reqBuilder.build()
        var attempt = 0
        val maxRetries = 2
        while (true) {
            try {
                var shouldRetryTransient = false
                val decoded = client.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        if (attempt < maxRetries && resp.code in setOf(502, 503, 504)) {
                            shouldRetryTransient = true
                            return@use null
                        }
                        if (reportErrors && resp.code >= 500) {
                            val serverHeader = resp.headers("server").joinToString(",").take(80)
                            TelemetryManager.recordNonFatal(
                                errorType = "ApiHttp${resp.code}",
                                errorMessage = "GET ${req.url.encodedPath} -> HTTP ${resp.code}: ${bodyStr.take(200)}",
                                contextMap = mapOf(
                                    "path" to req.url.encodedPath,
                                    "code" to resp.code.toString(),
                                    "attempt" to (attempt + 1).toString(),
                                    "retried" to (attempt > 0).toString(),
                                    "server" to serverHeader.ifBlank { "none" },
                                ),
                            )
                        }
                        throw IOException("HTTP ${resp.code}: ${bodyStr.ifBlank { resp.message }}")
                    }
                    resp.header("X-Poll-Interval-Ms")?.toLongOrNull()?.let { suggested ->
                        adaptivePollIntervalMs = suggested.coerceIn(8_000L, 25_000L)
                    }
                    json.decodeFromString<T>(bodyStr)
                }
                if (shouldRetryTransient) {
                    val baseDelayMs = if (attempt == 0) 600L else 1_500L
                    val jitterMs = kotlin.random.Random.nextLong(0L, 250L)
                    attempt += 1
                    kotlinx.coroutines.delay(baseDelayMs + jitterMs)
                    continue
                }
                return@withContext decoded as T
            } catch (e: SerializationException) {
                if (reportErrors) {
                    TelemetryManager.recordNonFatal(
                        errorType = "ApiJsonParseError",
                        errorMessage = "GET ${req.url.encodedPath}: ${e.message.orEmpty()}",
                        throwable = e,
                        contextMap = mapOf("path" to req.url.encodedPath),
                    )
                }
                throw e
            } catch (e: SocketTimeoutException) {
                if (attempt < maxRetries) {
                    val baseDelayMs = if (attempt == 0) 600L else 1_500L
                    val jitterMs = kotlin.random.Random.nextLong(0L, 250L)
                    attempt += 1
                    kotlinx.coroutines.delay(baseDelayMs + jitterMs)
                    continue
                }
                if (reportErrors) {
                    TelemetryManager.recordNonFatal(
                        errorType = "ApiTimeout",
                        errorMessage = "GET ${req.url.encodedPath} timed out",
                        throwable = e,
                        contextMap = mapOf(
                            "path" to req.url.encodedPath,
                            "attempt" to (attempt + 1).toString(),
                            "retried" to (attempt > 0).toString(),
                        ),
                    )
                }
                throw e
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    private suspend inline fun <reified T> executePost(
        url: String,
        jsonBody: String,
        reportErrors: Boolean = true,
    ): T =
        withContext(Dispatchers.IO) {
            val mediaType = "application/json; charset=utf-8".toMediaType()
            val req = Request.Builder()
                .url(url)
                .post(jsonBody.toRequestBody(mediaType))
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        if (reportErrors && resp.code >= 500) {
                            val serverHeader = resp.headers("server").joinToString(",").take(80)
                            TelemetryManager.recordNonFatal(
                                errorType = "ApiHttp${resp.code}",
                                errorMessage = "POST ${req.url.encodedPath} -> HTTP ${resp.code}: ${bodyStr.take(200)}",
                                contextMap = mapOf(
                                    "path" to req.url.encodedPath,
                                    "code" to resp.code.toString(),
                                    "server" to serverHeader.ifBlank { "none" },
                                ),
                            )
                        }
                        throw IOException("HTTP ${resp.code}: ${bodyStr.ifBlank { resp.message }}")
                    }
                    json.decodeFromString<T>(bodyStr)
                }
            } catch (e: SerializationException) {
                if (reportErrors) {
                    TelemetryManager.recordNonFatal(
                        errorType = "ApiJsonParseError",
                        errorMessage = "POST ${req.url.encodedPath}: ${e.message.orEmpty()}",
                        throwable = e,
                        contextMap = mapOf("path" to req.url.encodedPath),
                    )
                }
                throw e
            }
        }

    private suspend inline fun <reified T> executeMethod(
        url: String,
        method: String,
        jsonBody: String?,
    ): T =
        withContext(Dispatchers.IO) {
            val mediaType = "application/json; charset=utf-8".toMediaType()
            val body = jsonBody?.toRequestBody(mediaType)
            val req = Request.Builder()
                .url(url)
                .method(method, body)
                .build()
            client.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("HTTP ${resp.code}: ${bodyStr.ifBlank { resp.message }}")
                }
                json.decodeFromString<T>(bodyStr)
            }
        }
}

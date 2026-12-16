package com.cityzip.live.ui.metro

import com.cityzip.live.location.JourneyPositionEstimator
import com.cityzip.live.model.JourneyPolylinePointDto
import com.cityzip.live.model.JourneyRouteOptionDto
import com.cityzip.live.model.JourneyStopDto
import com.cityzip.live.model.MetroJourneyRouteOptionDto
import com.cityzip.live.model.MetroStationDetailsResponse

/**
 * Converts a multi-leg [MetroJourneyRouteOptionDto] into a unified [JourneyRouteOptionDto]
 * so [com.cityzip.live.notifications.JourneyTrackingService] and [JourneyPositionEstimator]
 * can track Metro rides using GPS, `metro:<stop_id>` cell towers, and announcement cues.
 */
fun metroRouteToJourneyRouteOption(route: MetroJourneyRouteOptionDto): JourneyRouteOptionDto {
    val stopsOut = mutableListOf<JourneyStopDto>()
    val polyOut = mutableListOf<JourneyPolylinePointDto>()

    var cumDistM = 0.0
    var lastLat: Double? = null
    var lastLon: Double? = null

    fun appendPolyPt(lat: Double, lon: Double): Double {
        if (lat == 0.0 && lon == 0.0) return cumDistM
        val prevLat = lastLat
        val prevLon = lastLon
        if (prevLat != null && prevLon != null) {
            val stepM = JourneyPositionEstimator.approxDistM(prevLat, prevLon, lat, lon)
            if (stepM > 1.0) {
                cumDistM += stepM
                polyOut.add(JourneyPolylinePointDto(lat = lat, lon = lon, distM = cumDistM))
                lastLat = lat
                lastLon = lon
            }
        } else {
            polyOut.add(JourneyPolylinePointDto(lat = lat, lon = lon, distM = 0.0))
            lastLat = lat
            lastLon = lon
        }
        return cumDistM
    }

    var seq = 1
    route.legs.forEachIndexed { legIdx, leg ->
        val isWalk = leg.kind == "WALK"
        val legStops = leg.stops
        if (legStops.isEmpty()) return@forEachIndexed

        legStops.forEachIndexed { stopIdxInLeg, st ->
            // Avoid duplicating the shared interchange station node between consecutive legs
            val prevAdded = stopsOut.lastOrNull()
            val rawMetroStopId = st.stopId
            val prefixedId = "metro:$rawMetroStopId"
            val isDuplicateBoundary = prevAdded != null && prevAdded.stopId == prefixedId

            val distAtStop = if (st.lat != 0.0 || st.lon != 0.0) {
                appendPolyPt(st.lat, st.lon)
            } else {
                cumDistM
            }

            if (isDuplicateBoundary) {
                // Upgrade boundary station to reflect transition onto the upcoming line
                stopsOut[stopsOut.lastIndex] = prevAdded.copy(
                    lineKey = if (!isWalk) leg.lineKey else prevAdded.lineKey,
                    lineName = if (!isWalk) leg.lineName else prevAdded.lineName,
                    colorHex = if (!isWalk) leg.colorHex else prevAdded.colorHex,
                    directionHeadsign = if (!isWalk) leg.directionHeadsign else prevAdded.directionHeadsign,
                    isInterchange = true,
                    isWalkTransfer = isWalk || prevAdded.isWalkTransfer,
                    doorSide = st.doorSide ?: prevAdded.doorSide,
                )
            } else {
                // Only mark as an interchange if the route itself transfers onto a new leg here
                val isTransferPoint = legIdx > 0 && stopIdxInLeg == 0
                stopsOut.add(
                    JourneyStopDto(
                        stopId = prefixedId,
                        name = st.name,
                        lat = st.lat,
                        lon = st.lon,
                        sequence = seq++,
                        distanceFromOriginM = distAtStop,
                        lineKey = leg.lineKey,
                        lineName = leg.lineName,
                        colorHex = leg.colorHex,
                        directionHeadsign = leg.directionHeadsign,
                        isInterchange = isTransferPoint,
                        isWalkTransfer = isWalk,
                        doorSide = st.doorSide,
                        schematicX = st.x,
                        schematicY = st.y,
                    )
                )
            }
        }
    }

    val lineBadge = route.legs
        .firstOrNull { it.kind == "METRO" }
        ?.lineName
        ?.replace(" Line", "")
        ?: "Metro"

    return JourneyRouteOptionDto(
        routeId = "metro_${route.routeId}",
        routeNumber = lineBadge,
        headsign = route.legs.lastOrNull { it.kind == "METRO" }?.directionHeadsign.orEmpty(),
        totalDistanceM = cumDistM,
        stops = stopsOut,
        polyline = polyOut,
    )
}

/**
 * Computes the current interpolated schematic `(x, y)` coordinate for a live Metro journey
 * given the unified [JourneyRouteOptionDto] stops and along-route [estimatedDistM].
 */
fun interpolateMetroSchematicPosition(
    unifiedStops: List<JourneyStopDto>,
    estimatedDistM: Double,
    currentStopIndex: Int,
): Pair<Float, Float>? {
    if (unifiedStops.isEmpty()) return null
    val idx = currentStopIndex.coerceIn(0, unifiedStops.lastIndex)
    val cur = unifiedStops[idx]
    val next = unifiedStops.getOrNull(idx + 1) ?: return (cur.schematicX.toFloat() to cur.schematicY.toFloat())
    val span = (next.distanceFromOriginM - cur.distanceFromOriginM).coerceAtLeast(1.0)
    val t = ((estimatedDistM - cur.distanceFromOriginM) / span).toFloat().coerceIn(0f, 1f)
    val x = cur.schematicX.toFloat() + t * (next.schematicX.toFloat() - cur.schematicX.toFloat())
    val y = cur.schematicY.toFloat() + t * (next.schematicY.toFloat() - cur.schematicY.toFloat())
    return x to y
}

fun metroOriginName(fromStation: MetroStationDetailsResponse): String = fromStation.name
fun metroDestName(toStation: MetroStationDetailsResponse): String = toStation.name

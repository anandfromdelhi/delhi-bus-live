package com.cityzip.live.ui.corridor

import com.cityzip.live.model.ApproachingBusDto
import com.cityzip.live.model.BusClusterDto
import com.cityzip.live.model.CorridorStopDto
import com.cityzip.live.model.CorridorsResponse
import com.cityzip.live.model.DestinationInput
import com.cityzip.live.model.RoadCorridorDto
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private const val MERGE_CLUSTER_THRESHOLD_KM = 0.15

internal data class MergedCorridorsResult(
    val response: CorridorsResponse,
    val corridorDestinations: Map<String, List<String>>,
    val routeIdToDestinations: Map<String, List<DestinationInput>>,
)

private data class CorridorAccumulator(
    val corridorId: String,
    val roadLabel: String,
    val routeNumbers: LinkedHashSet<String>,
    val routeIds: LinkedHashSet<String>,
    val stopsById: LinkedHashMap<String, CorridorStopDto>,
    val busesByVehicleId: LinkedHashMap<String, ApproachingBusDto>,
    val destinationNames: LinkedHashSet<String>,
    val polylines: MutableList<List<List<Double>>>,
)

/**
 * Merges corridor responses across one or more user destinations into a single
 * unified [CorridorsResponse], deduplicating shared approach roads and buses while
 * tracking which destination(s) each road and route serves.
 */
internal fun mergeCorridorResponses(
    results: List<Pair<DestinationInput, CorridorsResponse>>,
    maxKm: Float,
): MergedCorridorsResult {
    if (results.isEmpty()) {
        return MergedCorridorsResult(
            response = CorridorsResponse(maxKm = maxKm.toDouble()),
            corridorDestinations = emptyMap(),
            routeIdToDestinations = emptyMap(),
        )
    }

    val routeIdToDestinations = LinkedHashMap<String, MutableList<DestinationInput>>()
    val corridorDestinations = LinkedHashMap<String, List<String>>()

    if (results.size == 1) {
        val (target, singleResp) = results.first()
        val destLabel = target.query.trim()
        for (corridor in singleResp.corridors) {
            corridorDestinations[corridor.corridorId] = listOf(destLabel)
            for (rid in corridor.routeIds) {
                routeIdToDestinations.getOrPut(rid) { mutableListOf() }.addDistinctTarget(target)
            }
        }
        return MergedCorridorsResult(
            response = singleResp,
            corridorDestinations = corridorDestinations,
            routeIdToDestinations = routeIdToDestinations,
        )
    }

    val accumulators = mutableListOf<CorridorAccumulator>()
    val firstOrigin = results.firstNotNullOfOrNull { it.second.origin }
    val alternateOrigins = results
        .flatMap { it.second.alternateOrigins }
        .distinctBy { it.stopId }

    for ((target, resp) in results) {
        val destLabel = target.query.trim()
        for (corridor in resp.corridors) {
            for (rid in corridor.routeIds) {
                routeIdToDestinations.getOrPut(rid) { mutableListOf() }.addDistinctTarget(target)
            }

            val existing = accumulators.firstOrNull { acc ->
                samePhysicalRoad(acc, corridor)
            }
            if (existing != null) {
                existing.routeNumbers.addAll(corridor.routeNumbers)
                existing.routeIds.addAll(corridor.routeIds)
                corridor.corridorStops.forEach { stop ->
                    existing.stopsById.putIfAbsent(stop.stopId, stop)
                }
                corridor.approachingBuses.forEach { bus ->
                    existing.busesByVehicleId.putIfAbsent(bus.vehicleId, bus)
                }
                corridor.corridorPolylines.forEach { poly ->
                    if (poly.size >= 2 && existing.polylines.none { it == poly }) {
                        existing.polylines.add(poly)
                    }
                }
                if (destLabel.isNotBlank()) {
                    existing.destinationNames.add(destLabel)
                }
            } else {
                val idx = accumulators.size
                val cid = "road_${idx}_${corridor.routeIds.take(3).joinToString("_")}"
                accumulators.add(
                    CorridorAccumulator(
                        corridorId = cid,
                        roadLabel = corridor.roadLabel,
                        routeNumbers = LinkedHashSet(corridor.routeNumbers),
                        routeIds = LinkedHashSet(corridor.routeIds),
                        stopsById = LinkedHashMap<String, CorridorStopDto>().apply {
                            corridor.corridorStops.forEach { put(it.stopId, it) }
                        },
                        busesByVehicleId = LinkedHashMap<String, ApproachingBusDto>().apply {
                            corridor.approachingBuses.forEach { put(it.vehicleId, it) }
                        },
                        destinationNames = LinkedHashSet<String>().apply {
                            if (destLabel.isNotBlank()) add(destLabel)
                        },
                        polylines = corridor.corridorPolylines
                            .filter { it.size >= 2 }
                            .distinct()
                            .toMutableList(),
                    )
                )
            }
        }
    }

    val mergedCorridors = accumulators.map { acc ->
        val sortedStops = acc.stopsById.values.sortedByDescending { it.distanceKm }
        val sortedBuses = acc.busesByVehicleId.values.sortedByDescending { it.distanceKm }
        val soonestEta = sortedBuses.minOfOrNull { it.etaMinutes }
        val cid = acc.corridorId
        corridorDestinations[cid] = acc.destinationNames.toList()
        RoadCorridorDto(
            corridorId = cid,
            roadLabel = acc.roadLabel,
            routeNumbers = acc.routeNumbers.toList(),
            routeIds = acc.routeIds.toList(),
            soonestEtaMin = soonestEta,
            corridorStops = sortedStops,
            approachingBuses = sortedBuses,
            busClusters = clusterApproachingBuses(sortedBuses),
            corridorKind = "direct",
            corridorPolylines = acc.polylines.toList(),
        )
    }.sortedWith(
        compareBy<RoadCorridorDto>(
            { if (it.soonestEtaMin != null) 0 else 1 },
            { it.soonestEtaMin ?: Int.MAX_VALUE },
            { -it.routeNumbers.size },
        )
    )

    val combinedDestLabel = results.joinToString(", ") { it.first.query.trim() }
    val distinctRoutesCount = mergedCorridors.flatMap { it.routeIds }.distinct().size
    val fallbackError = if (mergedCorridors.isEmpty()) {
        results.mapNotNull { it.second.error }.firstOrNull()
            ?: "No direct buses found for $combinedDestLabel."
    } else {
        null
    }

    return MergedCorridorsResult(
        response = CorridorsResponse(
            error = fallbackError,
            origin = firstOrigin,
            alternateOrigins = alternateOrigins,
            originMetro = results.firstNotNullOfOrNull { it.second.originMetro },
            destMetro = results.firstNotNullOfOrNull { it.second.destMetro },
            metroSuggestions = results
                .flatMap { it.second.metroSuggestions }
                .distinctBy { "${it.entryStation.stopId}:${it.exitStation.stopId}" }
                .take(3),
            originFeeders = results.firstOrNull()?.second?.originFeeders.orEmpty(),
            destFeeders = results
                .flatMap { it.second.destFeeders }
                .distinctBy { it.routeId }
                .take(4),
            destinationQuery = combinedDestLabel,
            maxKm = maxKm.toDouble(),
            totalMatchingRoutes = distinctRoutesCount,
            corridors = mergedCorridors,
        ),
        corridorDestinations = corridorDestinations,
        routeIdToDestinations = routeIdToDestinations,
    )
}

private fun samePhysicalRoad(acc: CorridorAccumulator, candidate: RoadCorridorDto): Boolean {
    if (acc.roadLabel.startsWith("via ") && acc.roadLabel == candidate.roadLabel) {
        return true
    }
    if (acc.routeIds.isEmpty() || candidate.routeIds.isEmpty()) return false
    val overlap = candidate.routeIds.count { it in acc.routeIds }
    val minSize = min(acc.routeIds.size, candidate.routeIds.size)
    return overlap > 0 && overlap * 2 >= minSize
}

internal fun clusterApproachingBuses(buses: List<ApproachingBusDto>): List<BusClusterDto> {
    if (buses.isEmpty()) return emptyList()
    val clusters = mutableListOf(mutableListOf(buses.first()))
    for (bus in buses.drop(1)) {
        val anchor = clusters.last().first().distanceKm
        if (abs(anchor - bus.distanceKm) <= MERGE_CLUSTER_THRESHOLD_KM) {
            clusters.last().add(bus)
        } else {
            clusters.add(mutableListOf(bus))
        }
    }
    return clusters.map { grp ->
        val avg = grp.sumOf { it.distanceKm } / grp.size
        BusClusterDto(
            anchorDistanceKm = (avg * 100.0).roundToInt() / 100.0,
            buses = grp,
        )
    }
}

private fun MutableList<DestinationInput>.addDistinctTarget(target: DestinationInput) {
    val norm = target.query.trim().lowercase()
    if (none { it.query.trim().lowercase() == norm }) {
        add(target)
    }
}

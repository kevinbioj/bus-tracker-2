package fr.kevinbioj.bustracker.stops

import fr.kevinbioj.bustracker.catalog.Favorite
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.naturalOrder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable

data class FavoriteStop(val favorite: Favorite, val stop: StopResult) {
	private val station: String get() = (favorite as? Favorite.Platform)?.station ?: stop.ref

	companion object {
		val order: Comparator<FavoriteStop> = compareBy(naturalOrder) { favorite: FavoriteStop -> favorite.stop.name }
			.thenBy { it.station }
			.thenBy(nullsLast(Line.order)) { it.stop.services.firstOrNull()?.line }
			.thenBy { it.stop.services.firstOrNull()?.isInbound }
			.thenBy { it.stop.ref }
	}
}

object StopSearch {
	private const val MINIMUM_LENGTH = 2

	/** Limite de l'API, par requête. */
	private const val MAXIMUM_REFS = 100

	@Serializable
	data class Response(val items: List<StopResult>)

	suspend fun search(query: String, countries: Set<String>, near: Coordinate?): List<StopResult> {
		if (query.trim().length < MINIMUM_LENGTH) return emptyList()
		return API.fetch(endpoint(query.trim(), countries, near))?.items.orEmpty()
	}

	suspend fun favorites(stations: Set<String>, platforms: Map<String, String>): List<FavoriteStop>? = coroutineScope {
		val describedPlatforms = async { describe(platforms.keys) }
		val describedStations = describe(stations + platforms.values)?.associateBy { it.ref } ?: return@coroutineScope null
		val found = describedPlatforms.await()?.associateBy { it.ref } ?: return@coroutineScope null
		val favorites = stations.mapNotNull { ref -> describedStations[ref]?.let { FavoriteStop(Favorite.Stop(ref), it) } } +
			platforms.mapNotNull { (ref, station) ->
				(found[ref] ?: describedStations[station])?.let { FavoriteStop(Favorite.Platform(ref, station), it) }
			}
		favorites.sortedWith(FavoriteStop.order)
	}

	suspend fun platforms(station: StopBoard.Stop): List<StopResult>? {
		if (station.mode == VehicleType.RAIL || station.stopPoints.size < 2) return emptyList()
		val platforms = API.fetch(Endpoint.of<Response>("stops", station.ref, "platforms"))?.items ?: return null
		return platforms.takeIf { it.size > 1 && it.any(StopResult::hasDestinations) }.orEmpty()
	}

	/** Nulles si le serveur ne répond pas. Une station qui n'existe plus manque à l'appel. */
	suspend fun describe(refs: Set<String>): List<StopResult>? = coroutineScope {
		val batches = refs.sorted().chunked(MAXIMUM_REFS).map { async { API.fetch(endpoint(it))?.items } }.awaitAll()
		if (null in batches) null else batches.filterNotNull().flatten()
	}

	fun endpoint(refs: Collection<String>) = Endpoint.of<Response>("stops", query = refs.map { "ref" to it })

	private fun endpoint(query: String, countries: Set<String>, near: Coordinate?) = Endpoint.of<Response>(
		"stops", "search",
		query = listOf("query" to query, "countryCodes" to countries.sorted().joinToString(",")) +
			near?.let { listOf("latitude" to it.latitude, "longitude" to it.longitude) }.orEmpty(),
	)
}

package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Favorite
import fr.kevinbioj.bustracker.catalog.FavoriteMark
import fr.kevinbioj.bustracker.catalog.FavoriteRow
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.journeys.PlatformBadge
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.naturalOrder
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.semibold
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/** Station trouvée par son nom. Un quai n'y figure que faute de station à laquelle le rattacher. */
@Serializable
data class StopResult(
	val ref: String,
	val name: String,
	/** Dans l'ordre d'affichage. */
	val networks: List<ServingNetwork>,
	val platformCode: String? = null,
	val temporary: Boolean = false,
	private val latitude: Double? = null,
	private val longitude: Double? = null,
) {
	@Serializable
	data class ServingNetwork(val id: Int, val lines: List<ServedLine>)

	val coordinate: Coordinate? get() = latitude?.let { latitude -> longitude?.let { Coordinate(latitude, it) } }

	val hasDestinations: Boolean get() = networks.any { network -> network.lines.any { it.directions.isNotEmpty() } }

	val services: List<Service>
		get() = networks.flatMap { network ->
			network.lines.flatMap { (line, directions) ->
				if (directions.isEmpty()) listOf(Service(network.id, line, "", isInbound = false))
				else directions.map { Service(network.id, line, it.label, it.direction == "INBOUND") }
			}
		}
}

@OptIn(ExperimentalSerializationApi::class)
@KeepGeneratedSerializer
@Serializable(with = ServedLineSerializer::class)
data class ServedLine(val line: Line, val directions: List<LineDestinations> = emptyList())

private object ServedLineSerializer : JsonTransformingSerializer<ServedLine>(ServedLine.generatedSerializer()) {
	override fun transformDeserialize(element: JsonElement): JsonElement = buildJsonObject {
		put("line", element)
		element.jsonObject["directions"]?.let { put("directions", it) }
	}
}

@Serializable
data class LineDestinations(val direction: String? = null, private val destinations: List<String>) {
	val label: String
		get() {
			val names = terminusNames(destinations)
			return destinations.map(names::getValue).distinct().joinToString(" / ")
		}
}

data class Service(val networkId: Int, val line: Line, val destination: String, val isInbound: Boolean)

private val platformSuffix = Regex(" [A-Z]$")

fun terminusNames(destinations: Collection<String>): Map<String, String> {
	val variants = destinations.distinct().groupBy { it.replace(platformSuffix, "") }
	return variants.flatMap { (name, group) -> group.map { it to if (group.size > 1) name else it } }.toMap()
}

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

	/** Limite de l'API. */
	private const val MAXIMUM_REFS = 100

	@Serializable
	data class Response(val items: List<StopResult>)

	/** Les arrêts des environs de [near] d'abord. Vide si rien ne correspond, ou si le serveur ne répond pas. */
	suspend fun search(query: String, countries: Set<String>, near: Coordinate?): List<StopResult> {
		if (query.trim().length < MINIMUM_LENGTH) return emptyList()
		return API.fetch(endpoint(query.trim(), countries, near))?.items.orEmpty()
	}

	suspend fun favorites(stations: Set<String>, platforms: Map<String, String>): List<FavoriteStop>? = coroutineScope {
		val describedPlatforms = async { describe(platforms.keys) }
		val describedStations = describe(stations + platforms.values)?.associateBy { it.ref } ?: return@coroutineScope null
		val found = describedPlatforms.await().orEmpty().associateBy { it.ref }
		val favorites = stations.mapNotNull { ref -> describedStations[ref]?.let { FavoriteStop(Favorite.Stop(ref), it) } } +
			platforms.mapNotNull { (ref, station) ->
				(found[ref] ?: describedStations[station])?.let { FavoriteStop(Favorite.Platform(ref, station), it) }
			}
		favorites.sortedWith(FavoriteStop.order)
	}

	suspend fun platforms(station: StopBoard.Stop): List<StopResult> {
		if (station.mode == VehicleType.RAIL || station.stopPoints.size < 2) return emptyList()
		val platforms = API.fetch(Endpoint.of<Response>("stops", station.ref, "platforms"))?.items.orEmpty()
		return platforms.takeIf { it.size > 1 && it.any(StopResult::hasDestinations) }.orEmpty()
	}

	/** Nulles si le serveur ne répond pas. Une station qui n'existe plus manque à l'appel. */
	suspend fun describe(refs: Set<String>): List<StopResult>? {
		if (refs.isEmpty()) return emptyList()
		return API.fetch(endpoint(refs))?.items
	}

	fun endpoint(refs: Set<String>) = Endpoint.of<Response>("stops", query = refs.sorted().take(MAXIMUM_REFS).map { "ref" to it })

	private fun endpoint(query: String, countries: Set<String>, near: Coordinate?) = Endpoint.of<Response>(
		"stops", "search",
		query = listOf("query" to query, "countryCodes" to countries.sorted().joinToString(",")) +
			near?.let { listOf("latitude" to it.latitude, "longitude" to it.longitude) }.orEmpty(),
	)
}

@Composable
fun StopResultRow(stop: StopResult, favorite: Favorite = Favorite.Stop(stop.ref)) {
	val model = LocalModel.current
	FavoriteRow(favorite) { openMenu ->
		ListRow({ model.showOnMap(Route.Stop(stop.ref)) }, openMenu) {
			Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
					Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
						Text(stop.name, Modifier.weight(1f, fill = false), style = Type.bodyLarge.semibold)
						stop.platformCode?.let { PlatformBadge(it) }
					}
					FavoriteMark(favorite)
				}
				if (stop.hasDestinations) {
					PlatformLines(stop, limit = 2)
				} else {
					for (network in stop.networks) NetworkLines(model.catalog.network(network.id), network.lines.map { it.line })
				}
			}
		}
	}
}

/** Logo du réseau, filet, puis toutes ses lignes, sur autant de rangs qu'il en faut. */
@Composable
private fun NetworkLines(network: Network?, lines: List<Line>) {
	if (lines.isEmpty()) return NetworkLogo(network, Modifier.size(44.dp, StopBadgeHeight))
	BesideLogo(network) {
		FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
			for (line in lines) LineBadge(line, StopBadgeHeight, 72.dp)
		}
	}
}

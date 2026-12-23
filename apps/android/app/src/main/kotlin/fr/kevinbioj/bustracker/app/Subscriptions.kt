package fr.kevinbioj.bustracker.app

import fr.kevinbioj.bustracker.data.Catalog
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.PositionKind
import fr.kevinbioj.bustracker.support.Bounds
import fr.kevinbioj.bustracker.support.Coordinate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** [lineIds] vide : le réseau entier. */
data class MapFilter(val networkId: Int, val lineIds: List<Int> = emptyList()) {
	val isByLine: Boolean get() = lineIds.isNotEmpty()

	/** Lignes choisies, une fois connues. */
	fun lines(catalog: Catalog): List<Line> = lineIds.mapNotNull(catalog::line)

	companion object {
		/** Limite du protocole temps réel : au-delà, le serveur refuse le message et coupe la connexion. */
		const val MAXIMUM_LINES = 50
	}

	/** Le même filtre, pour les routes de l'API. */
	val query: List<Pair<String, String>>
		get() = listOf("networkId" to networkId.toString()) + lineIds.map { "lineId" to it.toString() }
}

/** N'afficher que cette ligne ; nul si son réseau est inconnu. */
val Line.filter: MapFilter? get() = networkId?.let { MapFilter(it, listOf(id)) }

/** Natures de position à demander ; rien si toutes sont voulues. */
private fun positionTypes(kinds: Set<PositionKind>): List<String> =
	if (kinds.size == PositionKind.entries.size) emptyList() else kinds.map { it.name }.sorted()

/** Les mêmes, pour les routes de l'API. */
fun positionQuery(kinds: Set<PositionKind>): List<Pair<String, String>> =
	positionTypes(kinds).takeIf { it.isNotEmpty() }?.let { listOf("positionTypes" to it.joinToString(",")) }.orEmpty()

/** Messages du client dans `libraries/contracts/src/realtime.ts`. */
object ClientMessages {
	fun markers(
		bounds: Bounds, filter: MapFilter?, countries: Set<String>, kinds: Set<PositionKind>, selectedId: String?,
	): JsonObject = message("subscribe-markers") {
		// Emprise élargie, pour que les véhicules soient déjà là quand la carte glisse un peu.
		putBounds(bounds.expanded(ratio = 0.1, meters = 0.0))
		if (filter != null) {
			put("networkIds", numbers(listOf(filter.networkId)))
			if (filter.isByLine) put("lineIds", numbers(filter.lineIds))
		} else {
			put("countryCodes", strings(countries.sorted()))
		}
		positionTypes(kinds).takeIf { it.isNotEmpty() }?.let { put("positionTypes", strings(it)) }
		// Le véhicule consulté reste reçu même hors de l'écran.
		selectedId?.let { put("includeMarker", it) }
	}

	/** [bounds] nul : les arrêts ne sont pas affichés. */
	fun stops(bounds: Bounds?, filter: MapFilter?, withPoints: Boolean): JsonObject = message("subscribe-stops") {
		if (bounds == null) {
			put("subscription", JsonNull)
			return@message
		}
		val subscription = buildJsonObject {
			// Une station se cherche par son barycentre : il peut sortir de l'écran quand ses quais y sont encore.
			putBounds(bounds.expanded(ratio = 0.1, meters = if (withPoints) 500.0 else 0.0))
			put("withStopPoints", withPoints)
			if (filter != null) {
				put("networkIds", numbers(listOf(filter.networkId)))
				if (filter.isByLine) put("lineIds", numbers(filter.lineIds))
			}
		}
		put("subscription", subscription)
	}

	fun hasStops(message: JsonObject): Boolean = message["subscription"] != JsonNull

	fun journey(id: String?): JsonObject = message("watch-journey") { put("id", id?.let(::JsonPrimitive) ?: JsonNull) }

	fun stop(key: BoardKey?): JsonObject = message("watch-stop") {
		val stop = key?.let {
			buildJsonObject {
				put("ref", it.ref)
				put("direction", if (it.arrivals) "arrivals" else "departures")
			}
		}
		put("stop", stop ?: JsonNull)
	}

	fun nearby(center: Coordinate?): JsonObject = message("watch-nearby") {
		val position = center?.let {
			buildJsonObject {
				put("latitude", it.latitude)
				put("longitude", it.longitude)
			}
		}
		put("position", position ?: JsonNull)
	}

	private fun message(type: String, build: JsonObjectBuilder.() -> Unit) = buildJsonObject {
		put("type", type)
		build()
	}

	private fun JsonObjectBuilder.putBounds(bounds: Bounds) {
		put("swLat", bounds.south)
		put("swLon", bounds.west)
		put("neLat", bounds.north)
		put("neLon", bounds.east)
	}

	private fun numbers(values: List<Int>): JsonElement = buildJsonArray { values.forEach { add(it) } }

	private fun strings(values: List<String>): JsonElement = buildJsonArray { values.forEach { add(it) } }
}

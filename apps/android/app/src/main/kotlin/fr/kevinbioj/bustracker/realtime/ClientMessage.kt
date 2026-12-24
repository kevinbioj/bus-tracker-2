package fr.kevinbioj.bustracker.realtime

import fr.kevinbioj.bustracker.journeys.PositionKind
import fr.kevinbioj.bustracker.stops.BoardKey
import fr.kevinbioj.bustracker.support.Bounds
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

/** Messages de `realtimeClientMessageSchema`, dans `libraries/contracts/src/realtime.ts`. */
sealed interface ClientMessage {
	/** [seq] : numéro d'envoi, que le serveur rappelle dans les réponses aux abonnements par différences. */
	fun encode(seq: Int): JsonObject

	/** Emprise et filtre d'un abonnement. Des listes nulles ne filtrent rien. */
	data class Area(val bounds: Bounds, val networkIds: List<Int>? = null, val lineIds: List<Int>? = null)

	data class SubscribeMarkers(
		val area: Area,
		val positionTypes: List<PositionKind>? = null,
		val countryCodes: List<String>? = null,
		/** Course à garder même hors de l'emprise ou du filtre. */
		val includeMarker: String? = null,
	) : ClientMessage {
		override fun encode(seq: Int) = message("subscribe-markers") {
			put("seq", seq)
			putArea(area)
			putIfPresent("positionTypes", positionTypes?.map { it.name })
			putIfPresent("countryCodes", countryCodes)
			putIfPresent("includeMarker", includeMarker)
		}
	}

	/** [area] nulle : le serveur cesse d'envoyer des arrêts, et oublie ceux qu'il a envoyés. */
	data class SubscribeStops(val area: Area?, val withStopPoints: Boolean = false) : ClientMessage {
		override fun encode(seq: Int) = message("subscribe-stops") {
			put("seq", seq)
			put("subscription", area.orNull {
				putArea(it)
				put("withStopPoints", withStopPoints)
			})
		}
	}

	data class WatchJourney(val id: String?) : ClientMessage {
		override fun encode(seq: Int) = message("watch-journey") { put("id", JsonPrimitive(id)) }
	}

	data class WatchStop(val key: BoardKey?) : ClientMessage {
		override fun encode(seq: Int) = message("watch-stop") { put("stop", key?.let { json.encodeToJsonElement(it) } ?: JsonNull) }
	}

	data class WatchNearby(val center: Coordinate?) : ClientMessage {
		override fun encode(seq: Int) = message("watch-nearby") {
			put("position", center.orNull {
				put("latitude", it.latitude)
				put("longitude", it.longitude)
			})
		}
	}
}

private fun message(type: String, build: JsonObjectBuilder.() -> Unit) = buildJsonObject {
	put("type", type)
	build()
}

/** Le schéma attend `null`, et non un champ absent, pour se désabonner. */
private fun <T : Any> T?.orNull(build: JsonObjectBuilder.(T) -> Unit): JsonElement =
	if (this == null) JsonNull else buildJsonObject { build(this@orNull) }

private inline fun <reified T> JsonObjectBuilder.putIfPresent(name: String, value: T?) {
	if (value != null) put(name, json.encodeToJsonElement(value))
}

private fun JsonObjectBuilder.putArea(area: ClientMessage.Area) {
	area.bounds.sides.forEach { (side, value) -> put(side, value) }
	putIfPresent("networkIds", area.networkIds)
	putIfPresent("lineIds", area.lineIds)
}

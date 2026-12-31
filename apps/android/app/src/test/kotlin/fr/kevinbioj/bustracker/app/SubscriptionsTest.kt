package fr.kevinbioj.bustracker.app

import fr.kevinbioj.bustracker.filter.MapFilter
import fr.kevinbioj.bustracker.journeys.PositionKind
import fr.kevinbioj.bustracker.map.StopDetail
import fr.kevinbioj.bustracker.realtime.ClientMessage
import fr.kevinbioj.bustracker.stops.BoardDirection
import fr.kevinbioj.bustracker.stops.BoardKey
import fr.kevinbioj.bustracker.support.Bounds
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Messages attendus par `realtimeClientMessageSchema` (`libraries/contracts/src/realtime.ts`), qui a validé ceux
 * écrits ici. Le serveur coupe la connexion au premier qu'il refuse.
 */
class SubscriptionsTest {
	private val bounds = Bounds(-10.0, -10.0, 10.0, 10.0)
	private val everyKind = PositionKind.entries.toSet()

	private fun assertMessage(expected: String, message: JsonObject) = assertEquals(json.parseToJsonElement(expected), message)

	/** L'emprise déborde de [degrees] de chaque côté. */
	private fun assertBounds(message: JsonObject, degrees: Double) {
		val sides = listOf("swLat", "swLon", "neLat", "neLon").map { message.getValue(it).jsonPrimitive.double }
		assertTrue("$sides", sides.take(2).all { it < -degrees } && sides.drop(2).all { it > degrees })
	}

	private fun JsonObject.withoutBounds() = JsonObject(this - setOf("swLat", "swLon", "neLat", "neLon"))

	@Test
	fun `véhicules d'un filtre`() {
		val message = markersMessage(
			bounds, MapFilter(1, listOf(8, 9)), setOf("FR"), setOf(PositionKind.ESTIMATED, PositionKind.GPS), selectedId = "j",
		).encode(3)
		assertMessage(
			"""{"type":"subscribe-markers","seq":3,"networkIds":[1],"lineIds":[8,9],"positionTypes":["GPS","ESTIMATED"],"includeMarker":"j"}""",
			message.withoutBounds(),
		)
		assertBounds(message, 10.0)
	}

	@Test
	fun `véhicules sans filtre`() {
		val message = markersMessage(bounds, null, setOf("FR", "BE"), everyKind, selectedId = null).encode(1)
		assertMessage("""{"type":"subscribe-markers","seq":1,"countryCodes":["BE","FR"]}""", message.withoutBounds())
	}

	@Test
	fun `arrêts, demandés ou non`() {
		val shown = stopsMessage(bounds, MapFilter(1, listOf(8)), StopDetail.POINTS).encode(4)
		val hidden = stopsMessage(bounds, null, StopDetail.NONE).encode(5)
		val subscription = shown.getValue("subscription").jsonObject
		assertMessage("""{"withStopPoints":true,"networkIds":[1],"lineIds":[8]}""", subscription.withoutBounds())
		// 500 m de plus, pour les quais dont la station est hors de l'écran.
		val stations = stopsMessage(bounds, null, StopDetail.STATIONS).encode(6).getValue("subscription").jsonObject
		assertBounds(subscription, stations.getValue("neLat").jsonPrimitive.double)
		assertMessage("""{"type":"subscribe-stops","seq":5,"subscription":null}""", hidden)
		assertEquals(4, shown.getValue("seq").jsonPrimitive.int)
	}

	@Test
	fun `ce qu'on regarde, et l'arrêt de l'observation`() {
		assertMessage("""{"type":"watch-journey","id":"j"}""", ClientMessage.WatchJourney("j").encode(1))
		assertMessage("""{"type":"watch-journey","id":null}""", ClientMessage.WatchJourney(null).encode(1))
		assertMessage("""{"type":"watch-stop","stop":{"ref":"s","direction":"arrivals"}}""", ClientMessage.WatchStop(BoardKey("s", BoardDirection.ARRIVALS)).encode(1))
		assertMessage("""{"type":"watch-stop","stop":null}""", ClientMessage.WatchStop(null).encode(1))
		assertMessage("""{"type":"watch-nearby","position":null}""", ClientMessage.WatchNearby(null).encode(1))
		assertMessage("""{"type":"watch-nearby","position":{"latitude":1.0,"longitude":2.0}}""", ClientMessage.WatchNearby(Coordinate(1.0, 2.0)).encode(1))
	}
}

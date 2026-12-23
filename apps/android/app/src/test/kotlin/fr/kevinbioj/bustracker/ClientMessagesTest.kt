package fr.kevinbioj.bustracker

import fr.kevinbioj.bustracker.app.BoardKey
import fr.kevinbioj.bustracker.app.ClientMessages
import fr.kevinbioj.bustracker.app.MapFilter
import fr.kevinbioj.bustracker.data.PositionKind
import fr.kevinbioj.bustracker.data.numbered
import fr.kevinbioj.bustracker.support.Bounds
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Messages attendus par `realtimeClientMessageSchema` (`libraries/contracts/src/realtime.ts`), qui a validé ceux
 * écrits ici. Le serveur coupe la connexion au premier qu'il refuse.
 */
class ClientMessagesTest {
	private val bounds = Bounds(-10.0, -10.0, 10.0, 10.0)
	private val everyKind = PositionKind.entries.toSet()

	private fun assertMessage(expected: String, message: JsonObject) = assertEquals(json.parseToJsonElement(expected), message)

	/** L'emprise élargie d'un dixième de sa taille de chaque côté, plus la distance donnée. */
	private fun assertBounds(message: JsonObject, degrees: Double) {
		val expected = mapOf("swLat" to -degrees, "swLon" to -degrees, "neLat" to degrees, "neLon" to degrees)
		for ((name, value) in expected) assertEquals(name, value, message.getValue(name).jsonPrimitive.double, 1e-3)
	}

	private fun JsonObject.withoutBounds() = JsonObject(this - setOf("swLat", "swLon", "neLat", "neLon"))

	@Test
	fun `véhicules d'un filtre`() {
		val message = ClientMessages.markers(
			bounds, MapFilter(1, listOf(8, 9)), setOf("FR"), setOf(PositionKind.GPS, PositionKind.ESTIMATED), selectedId = "j",
		)
		// Le filtre remplace les pays : un réseau étranger choisi doit s'afficher.
		assertMessage(
			"""{"type":"subscribe-markers","networkIds":[1],"lineIds":[8,9],"positionTypes":["ESTIMATED","GPS"],"includeMarker":"j"}""",
			message.withoutBounds(),
		)
		assertBounds(message, 12.0)
	}

	@Test
	fun `véhicules sans filtre`() {
		val message = ClientMessages.markers(bounds, null, setOf("FR", "BE"), everyKind, selectedId = null)
		assertMessage("""{"type":"subscribe-markers","countryCodes":["BE","FR"]}""", message.withoutBounds())
	}

	@Test
	fun `arrêts, demandés ou non`() {
		val shown = ClientMessages.stops(bounds, MapFilter(1, listOf(8)), withPoints = true)
		val hidden = ClientMessages.stops(null, null, withPoints = false)
		val subscription = shown.getValue("subscription").jsonObject
		assertMessage("""{"withStopPoints":true,"networkIds":[1],"lineIds":[8]}""", subscription.withoutBounds())
		// 500 m de plus, pour les quais dont la station est hors de l'écran.
		assertBounds(subscription, 12.0045)
		assertMessage("""{"type":"subscribe-stops","subscription":null}""", hidden)
		assertTrue(ClientMessages.hasStops(shown))
		assertFalse(ClientMessages.hasStops(hidden))
	}

	@Test
	fun `seuls les abonnements portent un numéro`() {
		assertEquals(JsonPrimitive(3), numbered(ClientMessages.markers(bounds, null, setOf("FR"), everyKind, null), 3)["seq"])
		assertEquals(JsonPrimitive(4), numbered(ClientMessages.stops(null, null, false), 4)["seq"])
		assertFalse("seq" in numbered(ClientMessages.journey("j"), 5))
	}

	@Test
	fun `ce qu'on regarde, et l'arrêt de l'observation`() {
		assertMessage("""{"type":"watch-journey","id":"j"}""", ClientMessages.journey("j"))
		assertMessage("""{"type":"watch-journey","id":null}""", ClientMessages.journey(null))
		assertMessage("""{"type":"watch-stop","stop":{"ref":"s","direction":"arrivals"}}""", ClientMessages.stop(BoardKey("s", arrivals = true)))
		assertMessage("""{"type":"watch-nearby","position":{"latitude":1.0,"longitude":2.0}}""", ClientMessages.nearby(Coordinate(1.0, 2.0)))
	}

	@Test
	fun `la distance entre deux points voisins est en mètres`() {
		val rouen = Coordinate(49.44, 1.1)
		assertEquals(50.0, rouen.metersTo(rouen.offset(north = 30.0, east = 40.0)), 0.5)
	}

	@Test
	fun `l'emprise élargie reste dans les bornes que le serveur accepte`() {
		assertEquals(Bounds(-90.0, -180.0, 90.0, 180.0), Bounds(-85.0, -179.0, 85.0, 179.0).expanded(ratio = 0.1, meters = 500.0))
	}
}

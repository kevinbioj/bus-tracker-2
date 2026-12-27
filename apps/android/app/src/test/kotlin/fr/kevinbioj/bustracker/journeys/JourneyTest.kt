package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.support.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JourneyTest {
	private fun decode(extra: String) = json.decodeFromString<Journey>(
		"""{"id":"j","networkId":1,"updatedAt":"2026-12-23T14:00:00Z","inconnu":{"a":1},
		"position":{"latitude":49.4,"longitude":1.1,"type":"COMPUTED","recordedAt":"2026-12-23T14:00:00Z"}$extra}""",
	)

	private fun call(status: String = "SCHEDULED", times: String = "") =
		""","calls":[{"aimedTime":"2026-12-23T14:10:00Z","stopRef":"s","stopName":"n","stopOrder":1,"callStatus":"$status"$times}]"""

	private val realtime = ""","expectedTime":"2026-12-23T14:12:00Z""""

	@Test
	fun `nature de la position`() {
		assertEquals(PositionKind.SCHEDULED, decode("").positionKind)
		assertEquals(PositionKind.SCHEDULED, decode(call()).positionKind)
		assertEquals(PositionKind.SCHEDULED, decode(call("UNSCHEDULED", realtime)).positionKind)
		assertEquals(PositionKind.ESTIMATED, decode(call(times = realtime)).positionKind)
		assertEquals(PositionKind.ESTIMATED, decode(""","isAdded":true""").positionKind)
	}

	@Test
	fun `l'arrivée ne se compare qu'à un départ de même nature, et ne le suit pas`() {
		fun arrival(times: String) = decode(call(times = times)).calls.single().arrival?.best?.localTime
		assertNull(arrival(""))
		assertEquals("14:08", arrival(""","aimedArrivalTime":"2026-12-23T14:08:00Z""""))
		assertEquals("14:09", arrival("""$realtime,"aimedArrivalTime":"2026-12-23T14:08:00Z","expectedArrivalTime":"2026-12-23T14:09:00Z""""))
		assertNull(arrival("""$realtime,"aimedArrivalTime":"2026-12-23T14:08:00Z""""))
		assertNull(arrival(""","aimedArrivalTime":"2026-12-23T14:11:00Z""""))
	}

	@Test
	fun `un passage hors horaire n'est signalé que si la course, elle, était prévue`() {
		fun status(extra: String) = decode(extra).let { it.statusOf(it.calls.single()) }
		assertEquals(CallStatus.UNSCHEDULED, status(call("UNSCHEDULED")))
		assertEquals(CallStatus.SCHEDULED, status(""","isAdded":true""" + call("UNSCHEDULED")))
		assertEquals(CallStatus.SKIPPED, status(""","isAdded":true""" + call("SKIPPED")))
	}

	@Test
	fun `les arrêts déjà desservis précèdent, dans l'horaire théorique, le premier que publie le serveur`() {
		val scheduled = (0..2).map { decode(call()).calls.single().copy(stopOrder = it) }
		assertEquals(listOf(0), decode(call()).pastCalls(scheduled).map { it.stopOrder })
		assertEquals(emptyList<Call>(), decode("").pastCalls(scheduled))
	}

	@Test
	fun `l'heure réelle d'un arrêt desservi l'emporte sur l'horaire théorique, qui comble les autres`() {
		val scheduled = (0..4).map { decode(call()).calls.single().copy(stopOrder = it) }
		val passed = call(times = realtime).replace("calls", "passedCalls")
		val upcoming = call().replace("\"stopOrder\":1", "\"stopOrder\":3")
		fun past(extra: String, scheduled: List<Call>) =
			decode(extra).pastCalls(scheduled).map { it.stopOrder to it.departure.expected?.localTime }

		assertEquals(listOf(0 to null, 1 to "14:12", 2 to null), past(passed + upcoming, scheduled))
		// Sans l'horaire théorique, la desserte aurait des trous ; une course ajoutée n'en a pas.
		assertEquals(emptyList<Pair<Int, String?>>(), past(passed + upcoming, emptyList()))
		assertEquals(listOf(1 to "14:12"), past(""","isAdded":true""" + passed + upcoming, emptyList()))
	}

	@Test
	fun `l'horaire théorique ignore les courses ajoutées`() {
		val dated = ""","journeyRef":"N:ServiceJourney:1","serviceDate":"2026-12-23""""
		assertEquals(JourneyDate("N:ServiceJourney:1", "2026-12-23"), decode(dated).date)
		assertNull(decode("""$dated,"isAdded":true""").date)
		assertNull(decode("").date)
	}

	@Test
	fun `une page de girouette s'écrit de trois façons`() {
		val pages = decode(
			""","girouette":{"ledColor":"YELLOW","routeNumber":{"text":"F1"},"pages":[{"text":"seule"},[{"text":"a"},{"text":"b","scroll":true}],
			{"bitmap":{"width":1,"height":1,"palette":["led"],"rows":["0"]},"flash":true}]}""",
		).girouette?.pages.orEmpty()
		assertEquals("seule", (pages[0] as Girouette.Page.Lines).lines.single().text)
		assertEquals(listOf("a", "b"), (pages[1] as Girouette.Page.Lines).lines.map { it.text })
		assertTrue((pages[2] as Girouette.Page.Image).flash)
	}

	@Test
	fun `ce qu'on ne sait pas lire n'invalide pas la course`() {
		assertNull(decode(""","girouette":{"pages":42}""").girouette)
		val journey = decode(""","vehicle":{"id":null,"number":"12","type":"HOVERCRAFT"}""" + call("TELEPORTED"))
		assertEquals("12", journey.vehicle?.number)
		assertEquals(CallStatus.SCHEDULED, journey.statusOf(journey.calls.single()))
	}
}

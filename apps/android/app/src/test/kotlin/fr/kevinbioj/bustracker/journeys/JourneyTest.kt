package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.support.InterfaceLanguage
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.json
import fr.kevinbioj.bustracker.support.string
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class JourneyTest {
	@get:Rule
	val language = InterfaceLanguage()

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
		val located = decode(call(times = realtime)).let { it.copy(position = it.position.copy(type = PositionSource.GPS)) }
		assertEquals(PositionKind.GPS, located.positionKind)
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
	fun `arriver tôt au premier arrêt n'est pas une avance, le départ fait foi`() {
		val times = ""","expectedTime":"2026-12-23T14:10:00Z","aimedArrivalTime":"2026-12-23T14:10:00Z","expectedArrivalTime":"2026-12-23T13:55:00Z""""
		fun state(now: String, type: VehicleType = VehicleType.TRAMWAY) =
			CallState(decode(call(times = times)).calls.single(), type, isAdded = false, isCurrent = true, isLast = false, now = Instant.parse(now))
		assertNull(state("2026-12-23T13:50:00Z").delay)
		assertEquals("14:10", state("2026-12-23T13:50:00Z").label(TimeFormat.ABSOLUTE))
		assertNull(state("2026-12-23T13:50:00Z").note)
		assertEquals(string(R.string.at_quay), state("2026-12-23T14:00:00Z").note)
		assertEquals(string(R.string.at_stop), state("2026-12-23T14:00:00Z", VehicleType.BUS).note)
	}

	@Test
	fun `un passage à moins d'une minute est imminent, sauf s'il est déjà desservi`() {
		fun label(isPast: Boolean) = CallState(
			decode(call(times = realtime)).calls.single(), VehicleType.BUS, isPast = isPast, isLast = false, now = Instant.parse("2026-12-23T14:11:30Z"),
		).label(TimeFormat.RELATIVE)
		assertEquals(string(R.string.due), label(isPast = false))
		assertEquals("14:12", label(isPast = true))
	}

	@Test
	fun `un arrêt prévu à l'horaire annonce l'arrivée, puis le départ une fois à quai`() {
		val times = """$realtime,"aimedArrivalTime":"2026-12-23T14:05:00Z","expectedArrivalTime":"2026-12-23T14:08:00Z""""
		fun state(now: String, isBoarding: Boolean = false) = CallState(
			decode(call(times = times)).calls.single(), VehicleType.TRAMWAY, isAdded = false, isCurrent = true, isLast = false, isBoarding = isBoarding, now = Instant.parse(now),
		)
		val (approaching, dwelling) = "2026-12-23T14:00:00Z" to "2026-12-23T14:09:00Z"
		assertEquals("14:08", state(approaching).label(TimeFormat.ABSOLUTE))
		assertEquals(3L, state(approaching).delay)
		assertEquals("Arrêt de 4 minutes", state(approaching).note)
		assertEquals("14:12", state(approaching, isBoarding = true).label(TimeFormat.ABSOLUTE))
		assertEquals("14:12", state(dwelling).label(TimeFormat.ABSOLUTE))
		assertEquals(2L, state(dwelling).delay)
		assertEquals("À quai, départ dans 3 minutes", state(dwelling).note)
		assertEquals("À quai, départ dans 1 minute", state("2026-12-23T14:10:30Z").note)
		assertEquals("À quai, départ imminent", state("2026-12-23T14:11:30Z").note)
	}

	@Test
	fun `un arrêt supprimé garde son heure théorique, quel que soit le format`() {
		fun state(isJourneyCanceled: Boolean) = CallState(
			decode(call("SKIPPED", realtime)).calls.single(), VehicleType.TRAMWAY, isAdded = false, isJourneyCanceled = isJourneyCanceled, isCurrent = true, isLast = false,
			now = Instant.parse("2026-12-23T14:00:00Z"),
		)
		assertEquals(List(3) { "14:10" }, TimeFormat.entries.map(state(isJourneyCanceled = false)::label))
		assertFalse(state(isJourneyCanceled = false).isRealtime)
		assertEquals(string(R.string.stop_not_served), state(isJourneyCanceled = false).note)
		assertNull(state(isJourneyCanceled = true).note)
	}

	@Test
	fun `un passage hors horaire n'est signalé que si la course, elle, était prévue`() {
		fun status(extra: String) = decode(extra).let { it.calls.single().statusIn(it.isAdded) }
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
		assertEquals(CallStatus.SCHEDULED, journey.calls.single().statusIn(journey.isAdded))
	}
}

package fr.kevinbioj.bustracker

import fr.kevinbioj.bustracker.app.LiveData
import fr.kevinbioj.bustracker.app.Mirror
import fr.kevinbioj.bustracker.data.Girouette
import fr.kevinbioj.bustracker.data.Journey
import fr.kevinbioj.bustracker.data.PositionKind
import fr.kevinbioj.bustracker.data.ServerMessage
import fr.kevinbioj.bustracker.data.VehicleType
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Messages du serveur : ce qu'on en lit, et ce qu'il en reste. */
class ServerMessagesTest {
	private fun journey(extra: String = "") = """
		{"id":"j","networkId":1,"updatedAt":"2026-12-23T14:00:00Z","inconnu":{"a":1},
		"position":{"latitude":49.4,"longitude":1.1,"type":"COMPUTED","recordedAt":"2026-12-23T14:00:00Z"}$extra}"""

	private fun decode(extra: String) = json.decodeFromString<Journey>(journey(extra))

	private fun LiveData.receive(content: String) = receive(json.decodeFromString<ServerMessage>("""{"type":"update","at":"",$content}"""))

	// MARK: Courses

	@Test
	fun `nature de la position`() {
		fun call(status: String, expected: String?) =
			""","calls":[{"aimedTime":"a","stopRef":"s","stopName":"n","stopOrder":1,"callStatus":"$status","expectedTime":$expected}]"""
		assertEquals(PositionKind.SCHEDULED, decode("").positionKind)
		assertEquals(PositionKind.SCHEDULED, decode(call("SCHEDULED", null)).positionKind)
		assertEquals(PositionKind.SCHEDULED, decode(call("UNSCHEDULED", "\"b\"")).positionKind)
		assertEquals(PositionKind.ESTIMATED, decode(call("SCHEDULED", "\"b\"")).positionKind)
		assertEquals(PositionKind.ESTIMATED, decode(""","isAdded":true""").positionKind)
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
		assertEquals(VehicleType.UNKNOWN, decode(""","vehicle":{"id":null,"number":"12","type":"HOVERCRAFT"}""").vehicle?.type)
	}

	@Test
	fun `une course terminée reste affichable, mais signalée`() {
		val live = LiveData()
		live.receive(""""journey":{"id":"j","details":${journey()}}""")
		live.receive(""""journey":{"id":"j","unavailable":true}""")
		val state = live.journeys.getValue("j")
		assertTrue(state.isMissing)
		assertNotNull(state.details)
	}

	@Test
	fun `une course qui n'a plus de tracé perd l'ancien`() {
		val live = LiveData()
		live.receive(""""journey":{"id":"j","details":${journey(""","pathRef":"p"""")}}""")
		live.receive(""""journeyPaths":{"journeyId":"j","pathRef":"p","paths":{"path":{"v":1,"points":"???_pR"}}}""")
		assertNotNull(live.journeys.getValue("j").path)
		live.receive(""""journey":{"id":"j","details":${journey()}}""")
		assertNull(live.journeys.getValue("j").path)
	}

	// MARK: Collections envoyées par différences

	private val mirror = Mirror<String> { it.take(1) }

	@Test
	fun `les différences s'appliquent à la copie`() {
		mirror.apply(1, upsert = listOf("a1", "b1"), remove = emptyList())
		mirror.apply(1, upsert = listOf("b2"), remove = listOf("a"))
		assertEquals(mapOf("b" to "b2"), mirror.items)
	}

	@Test
	fun `après une reconnexion, l'ancienne copie reste jusqu'à la première réponse`() {
		mirror.apply(1, listOf("a1"), emptyList())
		mirror.restart()
		assertEquals(setOf("a"), mirror.items.keys)
		mirror.apply(2, listOf("b1"), emptyList())
		assertEquals(setOf("b"), mirror.items.keys)
	}

	@Test
	fun `une réponse en route quand on se désabonne est ignorée`() {
		mirror.apply(1, listOf("a1"), emptyList())
		mirror.clear(seq = 2)
		mirror.apply(1, listOf("b1"), emptyList())
		assertTrue(mirror.items.isEmpty())
		mirror.apply(3, listOf("c1"), emptyList())
		assertEquals(setOf("c"), mirror.items.keys)
		assertEquals(3, mirror.seq)
	}

	// MARK: Tableaux

	private fun departures(networkId: Int) =
		"""[{"stopName":"n","lineNetworkId":$networkId,"aimedTime":"a","callStatus":"SCHEDULED","tracked":false}]"""

	private fun board(networkId: Int) =
		"""{"stop":{"ref":"s","name":"n","latitude":1,"longitude":2,"mode":"BUS","networkId":1,"networkIds":[1],"arrivals":true,"stopPoints":[]},
		"departures":${departures(networkId)}}"""

	@Test
	fun `un tableau survit à un échec, et chaque sens a le sien`() {
		val live = LiveData()
		live.receive(""""stopDepartures":{"ref":"s","direction":"departures","departures":${board(2)}}""")
		live.receive(""""stopDepartures":{"ref":"s","direction":"departures","unavailable":true}""")
		assertTrue(live.board("s").hasFailed)
		assertNotNull(live.board("s").board)

		live.showArrivals("s", true)
		assertNull(live.board("s").board)
		assertEquals("n", live.describedBy("s")?.stop?.name)
		assertEquals(setOf(1, 2), live.neededNetworks(showsStopLines = true))
	}

	@Test
	fun `les départs d'un ancien point ne remplacent pas ceux du nouveau`() {
		val live = LiveData()
		live.searchNearby(Coordinate(1.0, 2.0), isAroundUser = true)
		live.receive(""""nearbyDepartures":{"latitude":5.0,"longitude":6.0,"departures":{"departures":${departures(1)}}}""")
		assertNull(live.nearby?.departures)
		live.receive(""""nearbyDepartures":{"latitude":1.0,"longitude":2.0,"departures":{"departures":${departures(1)}}}""")
		assertEquals(1, live.nearby?.departures?.size)
		// Le serveur ne renverrait rien pour la même question : la réponse déjà reçue doit rester.
		live.searchNearby(Coordinate(1.0, 2.0), isAroundUser = true)
		assertEquals(1, live.nearby?.departures?.size)
	}

	@Test
	fun `bouger la carte garde les départs affichés jusqu'aux nouveaux`() {
		val live = LiveData()
		live.searchNearby(Coordinate(1.0, 2.0), isAroundUser = true)
		live.receive(""""nearbyDepartures":{"latitude":1.0,"longitude":2.0,"departures":{"departures":${departures(1)}}}""")
		live.searchNearby(Coordinate(1.0, 2.0), isAroundUser = false)
		assertEquals(false, live.nearby?.isAroundUser)
		live.searchNearby(Coordinate(1.1, 2.0), isAroundUser = false)
		assertEquals(1, live.nearby?.departures?.size)
		live.receive(""""nearbyDepartures":{"latitude":1.1,"longitude":2.0,"departures":{"departures":[]}}""")
		assertEquals(0, live.nearby?.departures?.size)
	}

	@Test
	fun `les lignes des arrêts ne se chargent que si on les montre`() {
		val live = LiveData()
		live.receive(
			""""stops":{"seq":1,"upsert":[{"ref":"s","name":"n","latitude":1,"longitude":2,"mode":"BUS","networkId":1,
			"stopPoints":[{"ref":"p","latitude":1,"longitude":2,"lines":[{"id":4,"networkId":7}]}]}],"remove":[]}""",
		)
		assertEquals(setOf(7), live.neededNetworks(showsStopLines = true))
		assertTrue(live.neededNetworks(showsStopLines = false).isEmpty())
	}
}

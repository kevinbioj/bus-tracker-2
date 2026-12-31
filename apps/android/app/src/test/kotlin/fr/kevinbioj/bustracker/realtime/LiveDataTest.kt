package fr.kevinbioj.bustracker.realtime

import fr.kevinbioj.bustracker.realtime.ServerMessage.Changes
import fr.kevinbioj.bustracker.stops.BoardDirection
import fr.kevinbioj.bustracker.stops.BoardKey
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.support.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ce qu'il reste des messages du serveur. */
class LiveDataTest {
	private fun journey(extra: String = "") = """
		{"id":"j","networkId":1,"updatedAt":"2026-12-23T14:00:00Z","inconnu":{"a":1},
		"position":{"latitude":49.4,"longitude":1.1,"type":"COMPUTED","recordedAt":"2026-12-23T14:00:00Z"}$extra}"""

	private fun LiveData.receive(content: String) = receive(json.decodeFromString<ServerMessage>("""{"type":"update","at":"",$content}"""))

	// MARK: Courses

	@Test
	fun `une course terminée reste affichable`() {
		val live = LiveData()
		live.receive(""""journey":{"id":"j","details":${journey()}}""")
		live.receive(""""journey":{"id":"j","unavailable":true}""")
		assertEquals("j", live.journeys.getValue("j").details.value?.id)
		live.receive(""""journey":{"id":"inconnue","unavailable":true}""")
		assertEquals(Remote.Unavailable, live.journeys.getValue("inconnue").details)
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

	private fun Mirror<String>.apply(seq: Int, vararg upsert: String) = apply(Changes(seq, upsert.toList(), emptyList()))

	@Test
	fun `les différences s'appliquent à la copie`() {
		mirror.apply(1, "a1", "b1")
		mirror.apply(Changes(1, upsert = listOf("b2"), remove = listOf("a")))
		assertEquals(mapOf("b" to "b2"), mirror.items)
	}

	@Test
	fun `après une reconnexion, l'ancienne copie reste jusqu'à la première réponse`() {
		mirror.apply(1, "a1")
		mirror.restart()
		assertEquals(setOf("a"), mirror.items.keys)
		mirror.apply(2, "b1")
		assertEquals(setOf("b"), mirror.items.keys)
	}

	@Test
	fun `une réponse en route quand on se désabonne est ignorée`() {
		mirror.apply(1, "a1")
		mirror.clear(seq = 2)
		mirror.apply(1, "b1")
		mirror.apply(2, "b2")
		assertTrue(mirror.items.isEmpty())
		mirror.apply(3, "c1")
		assertEquals(setOf("c"), mirror.items.keys)
		assertEquals(3, mirror.seq)
	}

	// MARK: Tableaux

	private fun departures(networkId: Int) =
		"""[{"stopRef":"s","stopName":"n","lineNetworkId":$networkId,"aimedTime":"2026-12-23T14:00:00Z","callStatus":"SCHEDULED","tracked":false}]"""

	private fun board(networkId: Int) =
		"""{"stop":{"ref":"s","name":"n","latitude":1,"longitude":2,"mode":"BUS","networkId":1,"networkIds":[1],"arrivals":true,"stopPoints":[]},
		"departures":${departures(networkId)}}"""

	@Test
	fun `un tableau survit à un échec, et chaque sens a le sien`() {
		val live = LiveData()
		live.receive(""""stopDepartures":{"ref":"s","direction":"departures","departures":${board(2)}}""")
		live.receive(""""stopDepartures":{"ref":"s","direction":"departures","unavailable":true}""")
		assertNotNull(live.board("s").value)

		live.showBoard(BoardKey("s", BoardDirection.ARRIVALS))
		assertEquals(Remote.Loading, live.board("s"))
		live.receive(""""stopDepartures":{"ref":"s","direction":"arrivals","unavailable":true}""")
		assertEquals(Remote.Unavailable, live.board("s"))
		assertEquals("n", live.describedBy("s")?.stop?.name)
		assertEquals(setOf(1, 2), live.neededNetworks(showsStopLines = true))
	}

	@Test
	fun `les départs d'un ancien point ne remplacent pas ceux du nouveau`() {
		val live = LiveData()
		live.searchNearby(Coordinate(1.0, 2.0), isAroundUser = true)
		live.receive(""""nearbyDepartures":{"latitude":5.0,"longitude":6.0,"departures":{"departures":${departures(1)}}}""")
		assertEquals(Remote.Loading, live.nearby?.departures)
		live.receive(""""nearbyDepartures":{"latitude":1.0,"longitude":2.0,"departures":{"departures":${departures(1)}}}""")
		assertEquals(1, live.nearby?.departures?.value?.size)
		// Le serveur ne renverrait rien pour la même question : la réponse déjà reçue doit rester.
		live.searchNearby(Coordinate(1.0, 2.0), isAroundUser = true)
		assertEquals(1, live.nearby?.departures?.value?.size)
	}

	@Test
	fun `bouger la carte garde les départs affichés jusqu'aux nouveaux`() {
		val live = LiveData()
		live.searchNearby(Coordinate(1.0, 2.0), isAroundUser = true)
		live.receive(""""nearbyDepartures":{"latitude":1.0,"longitude":2.0,"departures":{"departures":${departures(1)}}}""")
		live.searchNearby(Coordinate(1.0, 2.0), isAroundUser = false)
		assertEquals(false, live.nearby?.isAroundUser)
		live.searchNearby(Coordinate(1.1, 2.0), isAroundUser = false)
		assertEquals(1, live.nearby?.departures?.value?.size)
		live.receive(""""nearbyDepartures":{"latitude":1.1,"longitude":2.0,"departures":{"departures":[]}}""")
		assertEquals(0, live.nearby?.departures?.value?.size)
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

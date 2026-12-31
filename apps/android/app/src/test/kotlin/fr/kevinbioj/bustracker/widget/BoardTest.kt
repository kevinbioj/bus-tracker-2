package fr.kevinbioj.bustracker.widget

import fr.kevinbioj.bustracker.catalog.Direction
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.InterfaceLanguage
import fr.kevinbioj.bustracker.support.Timestamp
import fr.kevinbioj.bustracker.support.json
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BoardTest {
	@get:Rule
	val language = InterfaceLanguage()

	private val now = Instant.parse("2026-12-31T10:00:00Z")
	private val metro = Line(3, number = "Métro")

	private fun departure(destination: String, minutes: Long, platform: String = "1", direction: Direction? = null, line: Int = 3) = Departure(
		stopRef = platform, stopName = "Théâtre des Arts", lineId = line, direction = direction, destination = destination,
		aimedTime = Timestamp(now + Duration.ofMinutes(minutes), "11:00"), tracked = false,
	)

	private fun board(vararg departures: Departure, loadedAt: Instant = now, end: Instant = now + Duration.ofHours(2)) =
		Board("Théâtre des Arts", departures.map { Passage(it, PicturedLine(metro)) }, loadedAt, end)

	private fun Board.summary(date: Instant = now) =
		destinations(date).map { it.name to it.passages.map { passage -> Duration.between(now, passage.departure.time.instant).toMinutes() } }

	@Test
	fun `les destinations d'un même sens se suivent, l'aller d'abord, avec leurs deux prochains passages`() {
		val board = board(
			departure("Boulingrin B", 1, "2", Direction.INBOUND), departure("Technopôle", 3, "1", Direction.OUTBOUND),
			departure("Georges Braque", 6, "1", Direction.OUTBOUND), departure("Boulingrin C", 8, "2", Direction.INBOUND),
			departure("Technopôle", 9, "1", Direction.OUTBOUND), departure("Technopôle", 15, "1", Direction.OUTBOUND),
		)
		assertEquals(listOf("Georges Braque" to listOf(6L), "Technopôle" to listOf(3L, 9L), "Boulingrin" to listOf(1L, 8L)), board.summary())
	}

	@Test
	fun `un terminus garde son nom quand un passage est parti`() {
		val board = board(departure("Boulingrin B", 1, "2"), departure("Boulingrin C", 8, "2"))
		assertEquals(listOf("Boulingrin" to listOf(8L)), board.summary(now + Duration.ofMinutes(2)))
	}

	@Test
	fun `sans sens annoncé, le quai rapproche les branches`() {
		val groups = splitByDirection(listOf(departure("A", 1, "1"), departure("C", 2, "2"), departure("B", 3, "1"), departure("A", 4, "3")))
		assertEquals(listOf(listOf("A", "B", "A"), listOf("C")), groups.map { group -> group.map { it.destination } })
	}

	@Test
	fun `le relevé se renouvelle au quart d'heure, moins souvent sans départ, jamais avant cinq minutes`() {
		fun minutes(board: Board?) = Duration.between(now, Board.nextRefresh(board, now)).toMinutes()
		val departure = departure("A", 40)
		assertEquals(15, minutes(board(departure)))
		assertEquals(30, minutes(board()))
		assertEquals(8, minutes(board(departure, end = now + Duration.ofMinutes(8))))
		assertEquals(5, minutes(board(departure, loadedAt = now - Duration.ofMinutes(14))))
		assertEquals(5, minutes(board(departure, end = now)))
		assertEquals(5, minutes(null))
	}

	@Test
	fun `le nombre de rangs suit la hauteur`() {
		fun occupied(count: Int, height: Float) = count * 22f + (count - 1) * fittingSpacing(count, height, 22f)
		val counts = (30..400).map { height ->
			fittingCount(14, height.toFloat(), 22f).also { assertTrue(occupied(it, height.toFloat()) <= height + 0.01f) }
		}
		assertEquals((1..14).toList(), counts.distinct())
		assertEquals(1, fittingCount(14, 10f, 22f))
		assertEquals(2, fittingCount(2, 400f, 22f))
	}

	@Test
	fun `le sens ne précise un choix que si le quai est partagé`() {
		val apart = LineDirection.of(3, listOf(departure("A", 1, "1", Direction.OUTBOUND), departure("B", 2, "2", Direction.INBOUND)))
		assertEquals(listOf(listOf("1") to null, listOf("2") to null), apart.map { it.platforms to it.direction })
		val shared = LineDirection.of(3, listOf(departure("A", 1, "1", Direction.OUTBOUND), departure("B", 2, "1", Direction.INBOUND)))
		assertEquals(listOf(Direction.OUTBOUND, Direction.INBOUND), shared.map { it.direction })
		assertEquals(2, shared.map { it.id }.distinct().size)
		assertEquals(listOf(LineDirection(3)), LineDirection.of(3, emptyList()))
	}

	@Test
	fun `un choix sans départ en ce moment reste proposé`() {
		val chosen = LineDirection(3, listOf("1"), listOf("A"))
		val other = LineDirection(3, listOf("2"), listOf("B"))
		assertEquals(listOf(chosen), mergeDirections(3, listOf(LineDirection(3)), listOf(chosen)))
		assertEquals(listOf(other, chosen), mergeDirections(3, listOf(other), listOf(chosen)))
		assertEquals(listOf(chosen), mergeDirections(3, listOf(chosen), listOf(chosen)))
		assertEquals(listOf(other), mergeDirections(3, listOf(other), listOf(LineDirection(4, listOf("1")))))
	}

	@Test
	fun `l'alarme de minute sonne au plus tard à la minute, et vaut pour elle`() {
		val set = Instant.parse("2026-12-31T10:00:00Z")
		val trigger = tickTrigger(set, nextMinute(set))
		val latest = trigger + Duration.between(set, trigger).multipliedBy(3).dividedBy(4)
		assertEquals(60.0, Duration.between(set, latest).toMillis() / 1000.0, 0.1)
		assertEquals(Instant.parse("2026-12-31T10:01:00Z"), roundedTick(trigger))
		assertEquals(Instant.parse("2026-12-31T10:01:00.300Z"), roundedTick(Instant.parse("2026-12-31T10:01:00.300Z")))
		assertEquals(Instant.parse("2026-12-31T10:02:00Z"), nextMinute(roundedTick(trigger)))
	}

	private class Answers(private val answers: Map<String, String>) : Responses {
		val asked = mutableListOf<String>()

		override suspend fun <T : Any> get(endpoint: Endpoint<T>): T? {
			val request = endpoint.url.encodedPath.removePrefix("/api/") + endpoint.url.query?.let { "?$it" }.orEmpty()
			asked += request
			return answers[request]?.let { json.decodeFromString(endpoint.response, it) }
		}
	}

	private fun answer(platform: String, destination: String, direction: String) = """{"stop":{"name":"Arts"},"at":"2026-12-31T11:00:00+01:00","departures":[
		{"stopRef":"$platform","stopName":"Arts","lineId":3,"direction":"$direction","destination":"$destination","tracked":false,
		"aimedTime":"2026-12-31T11:05:00+01:00","callStatus":"SCHEDULED"}]}"""

	@Test
	fun `des directions choisies sont demandées quai par quai, et il les faut toutes`() = runBlocking {
		val directions = listOf(LineDirection(3, listOf("q1"), listOf("A")), LineDirection(3, listOf("q2"), listOf("B")))
		val complete = Answers(
			mapOf("stops/q1/departures?lineId=3" to answer("q1", "A", "OUTBOUND"), "stops/q2/departures?lineId=3" to answer("q2", "B", "INBOUND")),
		)
		val board = BoardLoader(complete) { null }.load("station", directions, listOf(metro))
		assertEquals(listOf("A", "B"), board?.passages?.map { it.departure.destination })
		assertEquals(Instant.parse("2026-12-31T12:00:00Z"), board?.end)

		val partial = Answers(mapOf("stops/q1/departures?lineId=3" to answer("q1", "A", "OUTBOUND")))
		assertNull(BoardLoader(partial) { null }.load("station", directions, listOf(metro)))
	}
}

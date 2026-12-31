package fr.kevinbioj.bustracker.widget

import android.graphics.Bitmap
import fr.kevinbioj.bustracker.catalog.CatalogEndpoints
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.stops.StopSearch
import fr.kevinbioj.bustracker.stops.isRealtime
import fr.kevinbioj.bustracker.stops.terminusNames
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.Timestamp
import fr.kevinbioj.bustracker.support.naturalOrder
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable

@Serializable
data class StopDepartures(val stop: Stop, val departures: List<Departure>, val at: Timestamp) {
	@Serializable
	data class Stop(val name: String)

	val end: Instant
		get() {
			val horizon = at.instant + HORIZON
			return if (departures.size < LIMIT) horizon else minOf(horizon, departures.last().time.instant)
		}

	companion object {
		private val HORIZON: Duration = Duration.ofHours(2)
		private const val LIMIT = 15

		fun endpoint(ref: String, lines: Collection<Int> = emptyList()): Endpoint<StopDepartures> =
			Endpoint.of("stops", ref, "departures", query = lines.sorted().map { "lineId" to it })
	}
}

data class PicturedLine(val line: Line, val picture: Bitmap? = null)

data class Passage(val departure: Departure, val line: PicturedLine)

data class Destination(val name: String, val passages: List<Passage>)

data class Board(
	val stopName: String,
	val passages: List<Passage>,
	val loadedAt: Instant,
	val end: Instant,
	val line: PicturedLine? = null,
) {
	fun upcoming(now: Instant): List<Passage> = passages.filter { it.departure.time.instant >= now }

	fun destinations(now: Instant, order: Comparator<String> = naturalOrder): List<Destination> {
		val lines = passages.associate { it.departure to it }
		return splitByDirection(passages.map { it.departure }, order).flatMap { direction ->
			val names = terminusNames(direction.map { it.headsign })
			direction.filter { it.time.instant >= now }.groupBy { names.getValue(it.headsign) }.toSortedMap(order)
				.map { (name, departures) -> Destination(name, departures.take(2).map(lines::getValue)) }
		}
	}

	fun isRealtime(passage: Passage, now: Instant): Boolean =
		passage.departure.isRealtime && Duration.between(loadedAt, now) <= REFRESH_INTERVAL

	fun isStale(now: Instant): Boolean = Duration.between(loadedAt, now) >= STALE_AGE

	companion object {
		val REFRESH_INTERVAL: Duration = Duration.ofMinutes(15)
		val QUIET_REFRESH_INTERVAL: Duration = Duration.ofMinutes(30)
		val MINIMUM_REFRESH_INTERVAL: Duration = Duration.ofMinutes(5)
		private val STALE_AGE: Duration = Duration.ofMinutes(1)

		fun nextRefresh(board: Board?, now: Instant): Instant {
			val earliest = now + MINIMUM_REFRESH_INTERVAL
			if (board == null || board.end <= now) return earliest
			val interval = if (board.passages.isEmpty()) QUIET_REFRESH_INTERVAL else REFRESH_INTERVAL
			return maxOf(earliest, minOf(board.loadedAt + interval, board.end))
		}
	}
}

sealed interface WidgetContent {
	data class Unconfigured(val hint: String) : WidgetContent
	data object Unavailable : WidgetContent
	data class Departures(val board: Board) : WidgetContent
}

private data class BoardRequest(val ref: String, val lines: Set<Int> = emptySet())

class BoardLoader(private val responses: Responses, private val picture: suspend (Line) -> Bitmap?) {
	suspend fun servedLines(stop: String): List<Line> =
		responses.get(StopSearch.endpoint(setOf(stop)))?.items?.firstOrNull()?.networks.orEmpty()
			.flatMap { network -> network.lines.map { it.line } }

	suspend fun load(stop: String, line: Int, served: List<Line>): Board? {
		val board = load(listOf(BoardRequest(stop, setOf(line))), served) { true } ?: return null
		val known = served.firstOrNull { it.id == line }
		return board.copy(line = if (known != null) PicturedLine(known, picture(known)) else board.passages.firstOrNull()?.line)
	}

	suspend fun load(stop: String, directions: List<LineDirection>, served: List<Line>): Board? {
		val known = served.map { it.id }.toSet()
		val selected = directions.filter { served.isEmpty() || it.line in known }
		if (selected.isEmpty()) return load(listOf(BoardRequest(stop)), served) { true }
		val wholeLines = selected.filter { it.platforms.isEmpty() }.map { it.line }.toSet()
		val requests = selected.filter { it.line !in wholeLines }
			.flatMap { direction -> direction.platforms.map { it to direction.line } }
			.groupBy({ it.first }, { it.second })
			.map { (platform, lines) -> BoardRequest(platform, lines.toSet()) } +
			listOfNotNull(BoardRequest(stop, wholeLines).takeIf { wholeLines.isNotEmpty() })
		return load(requests, served) { departure -> selected.any { it.includes(departure) } }
	}

	private suspend fun load(requests: List<BoardRequest>, served: List<Line>, isWanted: (Departure) -> Boolean): Board? = coroutineScope {
		val found = requests.map { async { responses.get(StopDepartures.endpoint(it.ref, it.lines)) } }.awaitAll().filterNotNull()
		if (found.size < requests.size) return@coroutineScope null
		val end = found.minOf { it.end }
		val departures = found.flatMap { it.departures }.filter { it.time.instant <= end && isWanted(it) }.sortedBy { it.time.instant }

		val shown = departures.mapNotNull { it.lineId }.toSet()
		val known = served.associateBy { it.id }
		val missing = (shown - known.keys).map { async { responses.get(CatalogEndpoints.line(it)) } }.awaitAll().filterNotNull()
		val lines = (known.filterKeys { it in shown }.values + missing)
			.map { async { it.id to PicturedLine(it, picture(it)) } }.awaitAll().toMap()
		val passages = departures.mapNotNull { departure -> lines[departure.lineId]?.let { Passage(departure, it) } }
		if (passages.isEmpty() && departures.isNotEmpty()) return@coroutineScope null
		Board(found.first().stop.name, passages, found.minOf { it.at.instant }, end)
	}
}

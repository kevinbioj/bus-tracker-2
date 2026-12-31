package fr.kevinbioj.bustracker.widget

import android.util.SizeF
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.journeys.CallStatus
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.stops.isRealtime
import fr.kevinbioj.bustracker.stops.isSkipped
import fr.kevinbioj.bustracker.stops.note
import fr.kevinbioj.bustracker.stops.timeLabel
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.format
import fr.kevinbioj.bustracker.support.minutesBetween
import fr.kevinbioj.bustracker.support.string
import java.time.Instant
import kotlin.math.max

enum class WidgetKind { STOP, LINE }

class Strip(val leading: Piece, val trailing: Piece?, val description: String, val topPadding: Float = 0f)

class WidgetPicture(
	val padding: Float,
	val header: Strip?,
	val rows: List<Strip>,
	val message: Strip?,
	val refresh: Piece?,
	val refreshDescription: String,
	val isRefreshing: Boolean,
)

data class WidgetMoment(val now: Instant, val timeFormat: TimeFormat, val isFrozen: Boolean = false, val isRefreshing: Boolean = false)

fun fittingCount(items: Int, height: Float, rowHeight: Float): Int =
	minOf(items, max(1, ((height + MINIMUM_SPACING) / (rowHeight + MINIMUM_SPACING)).toInt()))

fun fittingSpacing(count: Int, height: Float, rowHeight: Float): Float =
	((height - count * rowHeight) / max(1, count - 1)).coerceIn(MINIMUM_SPACING, MAXIMUM_SPACING)

private const val MINIMUM_SPACING = 3f
private const val MAXIMUM_SPACING = 10f

class WidgetPainter(
	private val kind: WidgetKind,
	size: SizeF,
	private val moment: WidgetMoment,
	private val colors: WidgetColors,
	private val fonts: WidgetFonts,
	private val scale: Float,
) {
	private val isSmall = size.width < SMALL_WIDTH
	private val padding = if (size.height < SHORT_HEIGHT) 10f else 16f
	private val width = max(1f, size.width - 2 * padding)
	private val height = max(1f, size.height - 2 * padding)
	private val now = moment.now
	private val format = if (moment.isFrozen) TimeFormat.ABSOLUTE else moment.timeFormat

	fun paint(content: WidgetContent): WidgetPicture = when (content) {
		is WidgetContent.Unconfigured -> hint(content.hint, refresh = null)
		is WidgetContent.Unavailable -> hint(string(R.string.widget_unavailable), refreshPiece(age = null, colors.secondary))
		is WidgetContent.Departures -> paint(content.board)
	}

	private fun hint(text: String, refresh: Piece?) =
		picture(header = null, rows = emptyList(), message = Strip(paragraph(text), null, text), refresh = refresh)

	private fun picture(header: Strip?, rows: List<Strip>, message: Strip?, refresh: Piece?, age: String? = null) = WidgetPicture(
		padding, header, rows, message, refresh, listOfNotNull(string(R.string.refresh), age).joinToString(", "), moment.isRefreshing,
	)

	private fun paragraph(text: String) = ParagraphPiece(text, fonts.regular, 13 * scale, colors.secondary, width)

	private fun refreshPiece(age: String?, color: Int) =
		RefreshPiece(age, fonts.regular, 12 * scale, color, showsArrow = !moment.isRefreshing)

	private fun paint(board: Board): WidgetPicture {
		val age = if (moment.isFrozen) board.loadedAt.format("HH:mm") else ageLabel(board)
		val refresh = refreshPiece(age.takeUnless { isSmall }, if (board.isStale(now)) colors.doubtful else colors.secondary)
		val header = header(board, refresh)
		val room = height - header.leading.height - HEADER_SPACING
		val rows = when (kind) {
			WidgetKind.STOP -> passageRows(board, room)
			WidgetKind.LINE -> destinationRows(board, room)
		}
		val nothing = string(R.string.no_departure_before, board.end.format("HH:mm"))
		return picture(header, rows, Strip(paragraph(nothing), null, nothing).takeIf { rows.isEmpty() }, refresh, age)
	}

	private fun ageLabel(board: Board): String = when (val minutes = minutesBetween(board.loadedAt, now)) {
		in Long.MIN_VALUE..0 -> "< 1 min"
		in 1..59 -> "$minutes min"
		else -> "${minutes / 60}h${(minutes % 60).toString().padStart(2, '0')}"
	}

	private fun header(board: Board, refresh: Piece): Strip {
		val line = board.line?.takeIf { kind == WidgetKind.LINE }
		val spacing = if (kind == WidgetKind.STOP) 6f else if (isSmall) 5f else 8f
		val mark = line?.let { if (isSmall) mark(it, 18f, 44f) else mark(it, MARK_HEIGHT, MARK_WIDTH) }
		val room = width - refresh.width - 2 * spacing - (mark?.let { it.width + spacing } ?: 0f)
		val title = TextPiece(
			board.stopName, fonts.bold, (if (isSmall) 13 else 17) * scale, colors.label, room,
			minimumScale = if (kind == WidgetKind.LINE) 0.8f else 1f,
		)
		val pieces = listOfNotNull(mark, title)
		val height = max(pieces.maxOf { it.height }, refresh.height)
		return Strip(
			GroupPiece.row(pieces, spacing, height), null, listOfNotNull(line?.line?.label, board.stopName).joinToString(", "),
		)
	}

	private fun mark(line: PicturedLine, height: Float, maxWidth: Float) = LinePiece(line, height, maxWidth, fonts.bold)

	private fun <T> rows(items: List<T>, room: Float, rowHeight: Float, row: (T, Float) -> Strip): List<Strip> {
		if (items.isEmpty()) return emptyList()
		val count = fittingCount(items.size, room, rowHeight)
		val spacing = fittingSpacing(count, room, rowHeight)
		return items.take(count).mapIndexed { index, item -> row(item, if (index == 0) HEADER_SPACING else spacing) }
	}

	private fun passageRows(board: Board, room: Float): List<Strip> {
		val rowHeight = (if (isSmall) 32 else 22) * scale
		return rows(board.upcoming(now), room, rowHeight) { passage, spacing ->
			if (isSmall) stackedPassage(passage, board, rowHeight, spacing) else singlePassage(passage, board, rowHeight, spacing)
		}
	}

	private fun singlePassage(passage: Passage, board: Board, rowHeight: Float, spacing: Float): Strip {
		val departure = passage.departure
		val platform = departure.platformName?.let { PlatformPiece(it, fonts.bold, 12 * scale, colors) }
		val trailing = GroupPiece.row(listOfNotNull(platform, time(passage, board, 15 * scale)), 8f, rowHeight)
		val mark = mark(passage.line, MARK_HEIGHT, MARK_WIDTH)
		val destination = destination(departure, 15 * scale, colors.label, width - trailing.width - 16 - mark.width - 8)
		return Strip(GroupPiece.row(listOf(mark, destination), 8f, rowHeight), trailing, describe(passage), spacing)
	}

	private fun stackedPassage(passage: Passage, board: Board, rowHeight: Float, spacing: Float): Strip {
		val departure = passage.departure
		val marks = listOfNotNull(
			mark(passage.line, 17f, MARK_WIDTH), departure.platformName?.let { PlatformPiece(it, fonts.bold, 12 * scale, colors) },
		)
		val time = time(passage, board, 13 * scale)
		val firstHeight = max(marks.maxOf { it.height }, time.height)
		val first = GroupPiece.row(marks, 4f, firstHeight)
		val destination = destination(departure, 11 * scale, colors.secondary, width)
		val top = (rowHeight - firstHeight - 1 - destination.height) / 2
		val pieces = listOf(
			PlacedPiece(first, 0f, top),
			PlacedPiece(time, width - time.width, top + (firstHeight - time.height) / 2),
			PlacedPiece(destination, 0f, top + firstHeight + 1),
		)
		return Strip(GroupPiece(width, rowHeight, pieces), null, describe(passage), spacing)
	}

	private fun destination(departure: Departure, size: Float, color: Int, room: Float): Piece {
		val code = departure.missionCode?.let { TextPiece(it, fonts.code, size, color) }
		val name = TextPiece(departure.headsign, fonts.regular, size, color, room - (code?.let { it.width + 4 } ?: 0f))
		return GroupPiece.row(listOfNotNull(code, name), 4f, max(name.height, code?.height ?: 0f))
	}

	private fun destinationRows(board: Board, room: Float): List<Strip> {
		val destinations = board.destinations(now)
		val columns = listOf(
			columnWidth(destinations.filter { it.passages.size == 2 }.map { it.passages[0] }, board),
			columnWidth(destinations.map { it.passages.last() }, board),
		)
		val rowHeight = (if (isSmall) 32 else 19) * scale
		return rows(destinations, room, rowHeight) { destination, spacing ->
			val times = times(destination, board, columns.takeLast(destination.passages.size))
			val description = listOf(destination.name).plus(destination.passages.map { describeTime(it.departure) }).joinToString(", ")
			if (isSmall) {
				val name = TextPiece(destination.name, fonts.regular, 12 * scale, colors.secondary, width)
				val top = (rowHeight - name.height - 1 - times.height) / 2
				val pieces = listOf(PlacedPiece(name, 0f, top), PlacedPiece(times, width - times.width, top + name.height + 1))
				Strip(GroupPiece(width, rowHeight, pieces), null, description, spacing)
			} else {
				val name = TextPiece(destination.name, fonts.regular, 15 * scale, colors.label, width - times.width - 12)
				Strip(
					GroupPiece.row(listOf(name), 0f, rowHeight), GroupPiece.row(listOf(times), 0f, rowHeight), description, spacing,
				)
			}
		}
	}

	private val timeSize get() = (if (isSmall) 13 else 15) * scale

	private fun columnWidth(passages: List<Passage>, board: Board): Float {
		val hasHours = passages.any { !isInMinutes(it.departure) }
		return max((if (hasHours) 50 else 30) * scale, passages.maxOfOrNull { time(it, board, timeSize).width } ?: 0f)
	}

	private fun times(destination: Destination, board: Board, columns: List<Float>): Piece {
		val times = destination.passages.map { time(it, board, timeSize) }
		val height = times.maxOf { it.height }
		var x = 0f
		val placed = times.zip(columns) { time, column ->
			PlacedPiece(time, x + column - time.width, (height - time.height) / 2).also { x += column + COLUMN_SPACING }
		}
		return GroupPiece(x - COLUMN_SPACING, height, placed)
	}

	private fun time(passage: Passage, board: Board, size: Float): Piece {
		val departure = passage.departure
		val isRealtime = board.isRealtime(passage, now)
		val color = if (isRealtime || !departure.isRealtime) accent(departure) else colors.label
		return TimePiece(
			departure.timeLabel(format, now).removeSuffix(MINUTES), fonts.bold, size, color, isRealtime, isStruck = departure.isSkipped,
		)
	}

	private fun accent(departure: Departure): Int = when {
		departure.isSkipped -> colors.cancelled
		departure.potentiallyCanceled -> colors.doubtful
		departure.callStatus == CallStatus.UNSCHEDULED -> colors.extraCall
		departure.isRealtime -> colors.onTime
		else -> colors.label
	}

	private fun isInMinutes(departure: Departure) = departure.timeLabel(format, now).endsWith(MINUTES)

	private fun describe(passage: Passage): String {
		val departure = passage.departure
		return listOfNotNull(
			passage.line.line.label, departure.missionCode, departure.headsign,
			departure.platformName?.let { string(R.string.platform_code, it) }, describeTime(departure),
		).joinToString(", ")
	}

	private fun describeTime(departure: Departure) =
		listOfNotNull(departure.timeLabel(format, now), departure.note()).joinToString(", ")

	companion object {
		const val SMALL_WIDTH = 240f
		private const val SHORT_HEIGHT = 120f
		private const val HEADER_SPACING = 6f
		private const val COLUMN_SPACING = 6f
		private const val MARK_WIDTH = 64f
		private const val MARK_HEIGHT = 22f
		private const val MINUTES = " min"
	}
}

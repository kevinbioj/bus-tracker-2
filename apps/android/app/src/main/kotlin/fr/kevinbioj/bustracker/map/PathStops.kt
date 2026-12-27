package fr.kevinbioj.bustracker.map

import fr.kevinbioj.bustracker.journeys.CallStatus
import fr.kevinbioj.bustracker.stops.StopMarker
import fr.kevinbioj.bustracker.stops.stopIdOf
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Hue
import fr.kevinbioj.bustracker.support.LineColors
import fr.kevinbioj.bustracker.support.WorldPoint
import fr.kevinbioj.bustracker.support.isDark
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt

/** Plus loin, le serveur ne regarderait qu'une partie des stations de l'écran, et leurs points se toucheraient. */
internal const val LINE_STOPS_MIN_ZOOM = 9.0

/** Les deux quais d'un arrêt n'y font qu'un point, sauf si la ligne change de rue d'un sens à l'autre. En mètres. */
private const val PLATFORM_DISTANCE = 100.0

/** Au-delà, en mètres, la ligne passe ailleurs que sur le tracé connu. */
private const val STOP_DISTANCE = 150.0

/** Écart, en mètres, entre les tracés de lignes qui passent par la même rue. */
private const val SHARED_PATH_DISTANCE = 25.0

/** Arrêt posé sur un tracé : [center], couleur de texte de la ligne, cerclé de [edge], sa couleur de fond. */
internal data class PathStop(
	/** À ouvrir au toucher : la station d'une ligne, le quai d'une course. */
	val ref: String,
	val coordinate: Coordinate,
	val name: String,
	/** Celles du nom. */
	val colors: LineColors,
	val edge: Int = colors.background,
	val center: Int = colors.foreground,
	val status: CallStatus = CallStatus.SCHEDULED,
	/** Rang dans la desserte, ou de la ligne parmi celles filtrées : à l'étroit, les premiers gardent leur nom. */
	val order: Int,
	/** Écart, en dp, entre les lignes extrêmes que l'arrêt dessert dans un faisceau : le point s'étire en pilule. */
	val span: Float = 0f,
	/** Direction de la pilule, en degrés depuis l'est, dans le sens des aiguilles d'une montre. */
	val angle: Float = 0f,
	/** Écart à [coordinate], en dp, dans le repère tourné de [angle]. */
	val shiftX: Float = 0f,
	val shiftY: Float = 0f,
	val isNarrow: Boolean = false,
	val isSelected: Boolean,
)

internal fun displayedCalls(content: MapContent): List<PathStop> {
	val drawn = content.journey ?: return emptyList()
	if (!drawn.showsCalls) return emptyList()
	val consulted = content.selectedStop?.ref?.let(::stopIdOf)
	return drawn.journey.calls.mapNotNull { call ->
		val coordinate = call.coordinate ?: return@mapNotNull null
		PathStop(
			ref = call.stopRef,
			coordinate = drawn.path?.snapped(coordinate) ?: coordinate,
			name = call.stopName,
			colors = drawn.colors,
			status = drawn.journey.statusOf(call),
			order = call.stopOrder,
			isSelected = stopIdOf(call.stopRef) == consulted,
		)
	}
}

/** Ligne filtrée, et la place de son tracé dans le faisceau. */
internal class BundledLine(val line: DrawnLine, val paths: List<BundledPath>) {
	val isShifted = paths.any { it.rank != 0.0 }
	private val pieces by lazy { paths.map { path -> path.coordinates.map { it.world } to path.rank } }

	/** [side] : écart à l'axe de la rue, en largeurs de trait. */
	class Place(val point: WorldPoint, val side: WorldPoint)

	/** Endroit du tracé le plus proche, ou rien s'il passe plus loin que [reach]. */
	fun nearest(point: WorldPoint, reach: Double): Place? {
		var bestDistance = reach
		var best: Place? = null
		for ((points, rank) in pieces) {
			for (index in 1..<points.size) {
				val (start, end) = points[index - 1] to points[index]
				val candidate = start.towards(end, point.shareAlong(start, end))
				val distance = point.distanceTo(candidate)
				if (distance > bestDistance || start == end) continue
				val length = start.distanceTo(end)
				bestDistance = distance
				// À droite du sens du tracé, comme `line-offset`.
				best = Place(candidate, WorldPoint(-(end.y - start.y) / length * rank, (end.x - start.x) / length * rank))
			}
		}
		return best
	}
}

internal data class LineStopsInput(
	val stops: List<StopMarker>, val lines: List<BundledLine>, val selectedRef: String?,
	/** Côté du monde, en dp. */
	val worldSize: Double,
)

internal fun lineStopsInput(content: MapContent, camera: MapCamera, bundle: List<BundledLine>): LineStopsInput? {
	val zoom = camera.viewport?.zoom ?: return null
	// Les tracés d'un filtre retiré restent en mémoire le temps que les suivants soient rangés.
	val lineIds = content.tracedLineIds
	val lines = bundle.filter { it.line.id in lineIds }
	if (zoom < LINE_STOPS_MIN_ZOOM || lines.isEmpty()) return null
	val selectedRef = content.selectedStop?.let { it.board?.stop?.ref ?: it.ref }
	return LineStopsInput(content.stops.toList(), lines, selectedRef, camera.worldSize)
}

/** Point d'une station sur l'axe de la rue, et les lignes qui s'y côtoient, dans l'ordre du réseau. */
private class Anchor(val point: WorldPoint, val lines: MutableList<BundledLine>)

internal fun placeLineStops(input: LineStopsInput): List<PathStop> = input.stops.flatMap { stop ->
	val meter = 1 / WorldPoint.metersPerUnit(stop.coordinate.latitude)
	val anchors = ArrayList<Anchor>()
	for (line in input.lines) {
		val platforms = stop.stopPoints.filter { point -> point.lines.any { it.id == line.line.id } }.map { it.coordinate.world }
		for (point in pointsOn(line, platforms, meter)) {
			val shared = anchors.firstOrNull {
				it.point.distanceTo(point) < PLATFORM_DISTANCE * meter && line.nearest(it.point, SHARED_PATH_DISTANCE * meter) != null
			}
			if (shared == null) anchors += Anchor(point, mutableListOf(line)) else if (line !in shared.lines) shared.lines += line
		}
	}
	anchors.map { place(stop, it, input) }
}

private fun pointsOn(line: BundledLine, platforms: List<WorldPoint>, meter: Double): List<WorldPoint> {
	val groups = ArrayList<MutableList<WorldPoint>>()
	for (platform in platforms) {
		val point = line.nearest(platform, STOP_DISTANCE * meter)?.point ?: platform
		val group = groups.firstOrNull { it.first().distanceTo(point) < PLATFORM_DISTANCE * meter }
		if (group == null) groups += mutableListOf(point) else group += point
	}
	return groups.map { group -> WorldPoint(group.map { it.x }.average(), group.map { it.y }.average()) }
}

private fun place(stop: StopMarker, anchor: Anchor, input: LineStopsInput): PathStop {
	val lines = anchor.lines
	// Où passe chaque trait à l'écran, en dp autour du point.
	val places = lines.map { line ->
		val place = line.nearest(anchor.point, Double.POSITIVE_INFINITY) ?: return@map WorldPoint(0.0, 0.0)
		WorldPoint(
			(place.point.x - anchor.point.x) * input.worldSize + place.side.x * PathsLayer.LINE_WIDTH,
			(place.point.y - anchor.point.y) * input.worldSize + place.side.y * PathsLayer.LINE_WIDTH,
		)
	}
	// Les deux traits les plus éloignés du faisceau, que la pilule relie.
	val (start, end) = places.flatMap { a -> places.map { b -> a to b } }.maxBy { (a, b) -> a.distanceTo(b) }
	val span = start.distanceTo(end)
	val (x, y) = if (span > 0) WorldPoint((end.x - start.x) / span, (end.y - start.y) / span) else WorldPoint(1.0, 0.0)
	val middle = start.towards(end, 0.5)
	val leader = lines.first()
	val colors = leader.line.colors
	// Des lignes différentes n'ont que leur couleur de texte en commun, quand elles l'ont.
	val isShared = lines.size > 1
	val center = if (!isShared || lines.all { it.line.colors.foreground == colors.foreground }) colors.foreground else Hue.WHITE
	return PathStop(
		ref = stop.ref,
		coordinate = anchor.point.coordinate,
		name = stop.name,
		colors = colors,
		edge = if (!isShared) colors.background else if (isDark(center)) Hue.WHITE else Hue.INK,
		center = center,
		order = input.lines.indexOf(leader),
		span = tenth(span),
		angle = tenth(atan2(y, x) * 180 / PI),
		shiftX = tenth(middle.x * x + middle.y * y),
		shiftY = tenth(middle.y * x - middle.x * y),
		isNarrow = isShared || leader.isShifted,
		isSelected = stop.ref == input.selectedRef,
	)
}

/** Au dixième : deux arrêts presque pareils partagent la même image. */
private fun tenth(value: Double): Float = (value * 10).roundToInt() / 10f

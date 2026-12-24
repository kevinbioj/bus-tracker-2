package fr.kevinbioj.bustracker.map

import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.WorldPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** Portion de tracé à écarter de l'axe de la rue de [rank] largeurs de trait, vers la droite du sens du tracé. */
data class BundledPath(val coordinates: List<Coordinate>, val rank: Double)

/** Range côte à côte les lignes d'un même tronc commun, comme `line-paths-bundle.ts` sur le site. */
class LineBundle private constructor(lines: List<List<List<Coordinate>>>, metersPerUnit: Double) {
	companion object {
		private const val MAXIMUM_STEP = 15.0
		private const val MATCH_DISTANCE = 20.0
		private const val MINIMUM_RUN_LENGTH = 60.0
		private const val RAMP_LENGTH = 60.0
		private const val RAMP_STEP = 3.0
		private val MINIMUM_PARALLEL_COSINE = cos(25 * PI / 180)

		/** Les tracés de chaque ligne ; de gauche à droite, un faisceau suit l'ordre des lignes. */
		fun paths(lines: List<List<List<Coordinate>>>): List<List<BundledPath>> {
			if (lines.size < 2) return lines.map { segments -> segments.map { BundledPath(it, 0.0) } }
			val latitudes = lines.flatten().flatten().map { it.latitude }
			if (latitudes.isEmpty()) return lines.map { emptyList() }
			val bundle = LineBundle(lines, WorldPoint.metersPerUnit(latitudes.average()))
			return lines.indices.map { line -> bundle.polylines.filter { it.line == line }.flatMap(bundle::pieces) }
		}
	}

	/** Points en mètres ; [lengths] mesure les pas qui les séparent. */
	private class Polyline(val line: Int, val points: List<WorldPoint>, val lengths: List<Double>)

	private data class Cell(val x: Int, val y: Int)

	private class Step(val polyline: Polyline, val index: Int)

	/** Autre ligne, et les pas du tracé qu'elle longe : 1 dans le même sens, -1 en sens inverse, 0 ailleurs. */
	private class Neighbor(val line: Int, val directions: IntArray, val isAlongside: BooleanArray)

	/** Portion bordée par les mêmes lignes de bout en bout. */
	private class Run(val start: Int, val end: Int, val size: Int, val rank: Double, val length: Double)

	private val scale = metersPerUnit
	private val polylines = lines.flatMapIndexed { line, segments -> segments.mapNotNull { polyline(line, it) } }
	private val grid = HashMap<Cell, MutableList<Step>>()

	init {
		for (polyline in polylines) {
			for (index in polyline.lengths.indices) {
				val a = cell(polyline.points[index])
				val b = cell(polyline.points[index + 1])
				for (x in min(a.x, b.x)..max(a.x, b.x)) {
					for (y in min(a.y, b.y)..max(a.y, b.y)) grid.getOrPut(Cell(x, y), ::ArrayList) += Step(polyline, index)
				}
			}
		}
	}

	private fun polyline(line: Int, coordinates: List<Coordinate>): Polyline? {
		val corners = coordinates.map { it.world }.map { WorldPoint(it.x * scale, it.y * scale) }
		val points = corners.take(1).toMutableList()
		val lengths = ArrayList<Double>()
		for (corner in corners.drop(1)) {
			val from = points.last()
			val length = from.distanceTo(corner)
			if (length == 0.0) continue
			val steps = ceil(length / MAXIMUM_STEP).toInt()
			for (step in 1..steps) {
				points += if (step == steps) corner else from.towards(corner, step.toDouble() / steps)
				lengths += length / steps
			}
		}
		return if (lengths.isEmpty()) null else Polyline(line, points, lengths)
	}

	private fun cell(point: WorldPoint) = Cell(floor(point.x / MATCH_DISTANCE).toInt(), floor(point.y / MATCH_DISTANCE).toInt())

	private fun neighbors(polyline: Polyline): List<Neighbor> {
		val directions = HashMap<Int, IntArray>()
		polyline.lengths.forEachIndexed { index, length ->
			val from = polyline.points[index]
			val to = polyline.points[index + 1]
			val middle = from.towards(to, 0.5)
			val cell = cell(middle)
			for (x in cell.x - 1..cell.x + 1) {
				for (y in cell.y - 1..cell.y + 1) {
					for (step in grid[Cell(x, y)].orEmpty()) {
						val other = step.polyline
						if (other.line == polyline.line) continue
						val a = other.points[step.index]
						val b = other.points[step.index + 1]
						val cosine = ((to.x - from.x) * (b.x - a.x) + (to.y - from.y) * (b.y - a.y)) / (length * other.lengths[step.index])
						if (abs(cosine) < MINIMUM_PARALLEL_COSINE || middle.distanceTo(a.towards(b, middle.shareAlong(a, b))) > MATCH_DISTANCE) continue
						directions.getOrPut(other.line) { IntArray(polyline.lengths.size) }[index] = if (cosine > 0) 1 else -1
					}
				}
			}
		}
		return directions.map { (line, steps) ->
			Neighbor(line, steps, smooth(BooleanArray(steps.size) { steps[it] != 0 }, polyline.lengths))
		}
	}

	/** Efface les séparations trop brèves pour se voir, puis les rapprochements trop brefs, comme à un croisement. */
	private fun smooth(flags: BooleanArray, lengths: List<Double>): BooleanArray {
		for (value in listOf(false, true)) {
			val original = flags.copyOf()
			var start = 0
			for (end in 1..original.size) {
				if (end < original.size && original[end] == original[start]) continue
				val isInside = start > 0 && end < original.size
				if (original[start] == value && isInside && lengths.subList(start, end).sum() < MINIMUM_RUN_LENGTH) flags.fill(!value, start, end)
				start = end
			}
		}
		return flags
	}

	private fun runs(polyline: Polyline): List<Run> {
		val neighbors = neighbors(polyline)
		val count = polyline.lengths.size
		val runs = ArrayList<Run>()
		var start = 0
		for (end in 1..count) {
			if (end < count && neighbors.all { it.isAlongside[end] == it.isAlongside[start] }) continue
			val present = neighbors.filter { it.isAlongside[start] }
			val place = present.count { it.line < polyline.line }
			// Toutes les lignes du faisceau se rangent selon le sens de la première d'entre elles.
			val leader = present.minByOrNull { it.line }?.takeIf { it.line < polyline.line }
			val sign = if (leader != null && (start..<end).sumOf { leader.directions[it] } < 0) -1 else 1
			runs += Run(start, end, present.size + 1, sign * (place - present.size / 2.0), polyline.lengths.subList(start, end).sum())
			start = end
		}
		return runs
	}

	/** Place de chaque point. D'un faisceau à l'autre, la ligne se décale peu à peu, là où elles sont le moins nombreuses. */
	private fun ranks(polyline: Polyline): DoubleArray {
		val runs = runs(polyline)
		val ranks = DoubleArray(polyline.points.size)
		runs.forEachIndexed { index, run ->
			val previous = runs.getOrNull(index - 1)?.takeIf { run.size <= it.size } ?: run
			val next = runs.getOrNull(index + 1)?.takeIf { run.size < it.size } ?: run
			val ramp = min(RAMP_LENGTH, run.length / 2)
			var distance = 0.0
			for (vertex in run.start..run.end) {
				val remaining = max(0.0, run.length - distance)
				ranks[vertex] = when {
					distance < ramp -> previous.rank + (run.rank - previous.rank) * distance / ramp
					remaining < ramp -> next.rank + (run.rank - next.rank) * remaining / ramp
					else -> run.rank
				}
				if (vertex < run.end) distance += polyline.lengths[vertex]
			}
		}
		return ranks
	}

	/** MapLibre n'écarte un tracé que d'un bloc : là où il se décale, il est débité en marches trop petites pour se voir. */
	private fun pieces(polyline: Polyline): List<BundledPath> {
		val ranks = ranks(polyline)
		val pieces = ArrayList<BundledPath>()
		var coordinates = ArrayList<Coordinate>()
		var current = Double.NaN
		fun add(from: WorldPoint, to: WorldPoint, rank: Double) {
			if (rank != current) {
				current = rank
				coordinates = arrayListOf(coordinate(from))
				pieces += BundledPath(coordinates, rank)
			}
			coordinates += coordinate(to)
		}
		polyline.lengths.forEachIndexed { index, length ->
			val from = polyline.points[index]
			val to = polyline.points[index + 1]
			val steps = if (ranks[index] == ranks[index + 1]) 1 else ceil(length / RAMP_STEP).toInt()
			for (step in 0..<steps) {
				val rank = ranks[index] + (ranks[index + 1] - ranks[index]) * (step + 0.5) / steps
				add(from.towards(to, step.toDouble() / steps), from.towards(to, (step + 1.0) / steps), round(rank * 100) / 100)
			}
		}
		return pieces
	}

	private fun coordinate(point: WorldPoint) = WorldPoint(point.x / scale, point.y / scale).coordinate
}

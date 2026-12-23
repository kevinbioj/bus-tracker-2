package fr.kevinbioj.bustracker.data

import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.PathCodec
import fr.kevinbioj.bustracker.support.WorldPoint
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

@Serializable
data class EncodedLinePath(val v: Int, val segments: List<String>) {
	val coordinates: List<List<Coordinate>>
		get() = segments.map { PathCodec.points(it, if (v == 1) 1e5 else 1e6) }.filter { it.size >= 2 }
}

@Serializable
data class EncodedJourneyPaths(val path: Path, val cancelled: EncodedLinePath? = null) {
	@Serializable
	data class Path(val points: String, val distances: String? = null)
}

/** Tracé d'une course, avec de quoi situer le véhicule dessus. */
class JourneyPath(encoded: EncodedJourneyPaths) {
	val coordinates: List<Coordinate> = PathCodec.points(encoded.path.points, 1e6)
	val cancelled: List<List<Coordinate>> = encoded.cancelled?.coordinates.orEmpty()
	private val distances = encoded.path.distances?.let { PathCodec.distances(it, coordinates.size) }.orEmpty()
	private val worldPoints = coordinates.map { it.world }

	/** Longueur cumulée, dans l'unité du plan. */
	private val lengths = DoubleArray(worldPoints.size).also { lengths ->
		for (index in 1..<worldPoints.size) {
			val (a, b) = worldPoints[index - 1] to worldPoints[index]
			lengths[index] = lengths[index - 1] + hypot(b.x - a.x, b.y - a.y)
		}
	}

	/**
	 * Part du tracé déjà parcourue, de 0 à 1. La distance parcourue prime quand elle est connue : elle ne
	 * confond pas les passages d'un tracé qui repasse au même endroit.
	 */
	fun progress(coordinate: Coordinate, traveled: Double?): Double {
		val total = lengths.lastOrNull() ?: return 0.0
		if (total <= 0) return 0.0
		if (traveled != null && distances.any { it != null }) {
			for (index in 1..<coordinates.size) {
				val from = distances[index - 1] ?: continue
				val to = distances[index] ?: continue
				if (to < traveled) continue
				val ratio = if (to == from) 0.0 else ((traveled - from) / (to - from)).coerceIn(0.0, 1.0)
				return (lengths[index - 1] + ratio * (lengths[index] - lengths[index - 1])) / total
			}
			return 1.0
		}

		val point = coordinate.world
		var bestDistance = Double.POSITIVE_INFINITY
		var bestLength = 0.0
		for (index in 1..<worldPoints.size) {
			val a = worldPoints[index - 1]
			val b = worldPoints[index]
			val dx = b.x - a.x
			val dy = b.y - a.y
			val squared = dx * dx + dy * dy
			val ratio = if (squared == 0.0) 0.0 else (((point.x - a.x) * dx + (point.y - a.y) * dy) / squared).coerceIn(0.0, 1.0)
			val distance = hypot(point.x - a.x - ratio * dx, point.y - a.y - ratio * dy)
			if (distance < bestDistance) {
				bestDistance = distance
				bestLength = lengths[index - 1] + ratio * sqrt(squared)
			}
		}
		return bestLength / total
	}

	/** Distance qui sépare un point du départ, le long du tracé. */
	fun metersFromOrigin(coordinate: Coordinate, traveled: Double?): Double =
		progress(coordinate, traveled) * (lengths.lastOrNull() ?: 0.0) * WorldPoint.metersPerUnit(coordinate.latitude)

	/** Coupe le tracé en deux : ce qui est parcouru, ce qui reste. */
	fun split(progress: Double): Pair<List<Coordinate>, List<Coordinate>> {
		val total = lengths.lastOrNull() ?: return emptyList<Coordinate>() to emptyList()
		val target = progress.coerceIn(0.0, 1.0) * total
		if (target <= 0.0) return emptyList<Coordinate>() to coordinates
		if (target >= total) return coordinates to emptyList()
		val index = lengths.indexOfFirst { it >= target }
		val span = lengths[index] - lengths[index - 1]
		val ratio = if (span == 0.0) 0.0 else (target - lengths[index - 1]) / span
		val (a, b) = worldPoints[index - 1] to worldPoints[index]
		val cut = WorldPoint(a.x + ratio * (b.x - a.x), a.y + ratio * (b.y - a.y)).coordinate
		return coordinates.subList(0, index) + cut to listOf(cut) + coordinates.subList(index, coordinates.size)
	}
}

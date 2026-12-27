package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.WorldPoint
import kotlinx.serialization.Serializable

@Serializable
data class EncodedLinePath(private val v: Int, private val segments: List<String>) {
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
	private companion object {
		const val SNAPPING_METERS = 60.0
	}

	val coordinates: List<Coordinate> = PathCodec.points(encoded.path.points, 1e6)
	val cancelled: List<List<Coordinate>> = encoded.cancelled?.coordinates.orEmpty()
	private val distances = encoded.path.distances?.let { PathCodec.distances(it, coordinates.size) }.orEmpty()
	internal val worldPoints = coordinates.map { it.world }
	private val cancelledWorldPoints by lazy { cancelled.map { segment -> segment.map { it.world } } }

	/** Longueur cumulée, dans l'unité du plan. */
	private val lengths = DoubleArray(worldPoints.size).also { lengths ->
		for (index in 1..<worldPoints.size) lengths[index] = lengths[index - 1] + worldPoints[index - 1].distanceTo(worldPoints[index])
	}

	internal val length: Double get() = lengths.lastOrNull() ?: 0.0

	/** Longueur parcourue après cette part du pas qui mène au point [index]. */
	internal fun lengthAt(index: Int, share: Double) = lengths[index - 1] + share * (lengths[index] - lengths[index - 1])

	/**
	 * Part du tracé déjà parcourue, de 0 à 1. La distance parcourue prime quand elle est connue : elle ne
	 * confond pas les passages d'un tracé qui repasse au même endroit.
	 */
	fun progress(coordinate: Coordinate, traveled: Double?): Double {
		if (length <= 0) return 0.0
		if (traveled != null && distances.any { it != null }) {
			for (index in 1..<coordinates.size) {
				val from = distances[index - 1] ?: continue
				val to = distances[index] ?: continue
				if (to < traveled) continue
				val share = if (to == from) 0.0 else ((traveled - from) / (to - from)).coerceIn(0.0, 1.0)
				return lengthAt(index, share) / length
			}
			return 1.0
		}

		val point = coordinate.world
		var bestDistance = Double.POSITIVE_INFINITY
		var bestLength = 0.0
		for (index in 1..<worldPoints.size) {
			val (start, end) = worldPoints[index - 1] to worldPoints[index]
			val share = point.shareAlong(start, end)
			val distance = point.distanceTo(start.towards(end, share))
			if (distance < bestDistance) {
				bestDistance = distance
				bestLength = lengthAt(index, share)
			}
		}
		return bestLength / length
	}

	fun metersFromOrigin(coordinate: Coordinate, traveled: Double?): Double =
		progress(coordinate, traveled) * length * WorldPoint.metersPerUnit(coordinate.latitude)

	internal fun pointAt(length: Double): WorldPoint {
		val index = lengths.indexOfFirst { it >= length }
		if (index < 0) return worldPoints.last()
		if (index == 0) return worldPoints.first()
		val span = lengths[index] - lengths[index - 1]
		return worldPoints[index - 1].towards(worldPoints[index], if (span == 0.0) 0.0 else (length - lengths[index - 1]) / span)
	}

	/** Un arrêt est au bord de la voie : son point sur le tracé, portions abandonnées comprises, à moins qu'il n'en soit loin. */
	fun snapped(coordinate: Coordinate): Coordinate {
		val point = coordinate.world
		var bestDistance = SNAPPING_METERS / WorldPoint.metersPerUnit(coordinate.latitude)
		var best: WorldPoint? = null
		for (points in listOf(worldPoints) + cancelledWorldPoints) {
			for (index in 1..<points.size) {
				val (start, end) = points[index - 1] to points[index]
				val candidate = start.towards(end, point.shareAlong(start, end))
				val distance = point.distanceTo(candidate)
				if (distance <= bestDistance) {
					bestDistance = distance
					best = candidate
				}
			}
		}
		return best?.coordinate ?: coordinate
	}

	/** Coupe le tracé en deux : ce qui est parcouru, ce qui reste. */
	fun split(progress: Double): Pair<List<Coordinate>, List<Coordinate>> {
		val target = progress.coerceIn(0.0, 1.0) * length
		if (target <= 0.0) return emptyList<Coordinate>() to coordinates
		if (target >= length) return coordinates to emptyList()
		val index = lengths.indexOfFirst { it >= target }
		val cut = pointAt(target).coordinate
		return coordinates.subList(0, index) + cut to listOf(cut) + coordinates.subList(index, coordinates.size)
	}
}

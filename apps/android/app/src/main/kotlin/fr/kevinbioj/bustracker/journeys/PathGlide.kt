package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.WorldPoint
import fr.kevinbioj.bustracker.support.forEachProjection
import kotlin.math.abs

/** Au-delà, en mètres, un point n'est pas sur le tracé. */
private const val TOLERANCE = 30.0

/** Un trajet plus long ne se déroule pas en une seconde : c'est un retour après une longue absence. */
private const val LONGEST_GLIDE = 1000.0

class PathGlide private constructor(private val path: JourneyPath, private val start: End, private val end: End) {
	/** [length] : longueur du tracé jusqu'à ce point. [dx], [dy] : écart entre le point et le tracé. */
	private class End(val length: Double, val dx: Double, val dy: Double)

	private fun between(from: Double, to: Double, share: Double) = from + (to - from) * share

	private fun length(share: Double) = between(start.length, end.length, share)

	fun progress(share: Double): Double = length(share) / path.length

	/** L'écart au tracé passe de celui du départ à celui de l'arrivée : ni l'un ni l'autre ne sont déplacés. */
	fun coordinate(share: Double): Coordinate {
		val point = path.pointAt(length(share))
		return WorldPoint(point.x + between(start.dx, end.dx, share), point.y + between(start.dy, end.dy, share)).coordinate
	}

	companion object {
		/** Rien si l'un des deux points est hors du tracé, ou si le suivre obligerait à un détour que le véhicule n'a pas fait. */
		fun along(path: JourneyPath, from: Coordinate, to: Coordinate): PathGlide? {
			val meter = 1 / WorldPoint.metersPerUnit(to.latitude)
			val straight = from.world.distanceTo(to.world)
			if (straight <= meter) return null
			val ends = passages(path, to.world, TOLERANCE * meter)
			// Un tracé peut repasser au même endroit : le plus court chemin est celui du même passage.
			val (start, end) = passages(path, from.world, TOLERANCE * meter).flatMap { start -> ends.map { start to it } }
				.minByOrNull { (start, end) -> abs(end.length - start.length) } ?: return null
			val length = abs(end.length - start.length)
			if (length > LONGEST_GLIDE * meter || length > 3 * straight + 50 * meter) return null
			return PathGlide(path, start, end)
		}

		private fun passages(path: JourneyPath, point: WorldPoint, reach: Double): List<End> {
			val passages = ArrayList<End>()
			var best: End? = null
			var bestDistance = Double.POSITIVE_INFINITY
			path.worldPoints.forEachProjection(point) { index, share, nearest, distance ->
				if (distance <= reach) {
					if (distance < bestDistance) {
						best = End(path.lengthAt(index, share), point.x - nearest.x, point.y - nearest.y)
						bestDistance = distance
					}
				} else {
					best?.let(passages::add)
					best = null
					bestDistance = Double.POSITIVE_INFINITY
				}
			}
			best?.let(passages::add)
			return passages
		}
	}
}

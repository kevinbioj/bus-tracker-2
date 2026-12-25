package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.WorldPoint
import kotlin.math.abs
import kotlin.math.hypot

/** Au-delà, en mètres, un point n'est pas sur le tracé. */
private const val TOLERANCE = 30.0

/** Un trajet plus long ne se déroule pas en une seconde : c'est un retour après une longue absence. */
private const val LONGEST_GLIDE = 1000.0

/** Déplacement d'un véhicule d'un point à un autre le long de son tracé. */
class PathGlide private constructor(private val path: JourneyPath, private val start: End, private val end: End) {
	/** [length] : longueur du tracé jusqu'à ce point. [dx], [dy] : écart entre le point et le tracé. */
	private class End(val length: Double, val dx: Double, val dy: Double) {
		val distance: Double get() = hypot(dx, dy)
	}

	private fun between(from: Double, to: Double, share: Double) = from + (to - from) * share

	private fun length(share: Double) = between(start.length, end.length, share)

	/** Part du tracé parcourue, de 0 à 1. */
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

		/** Le plus proche point de chaque passage du tracé à portée. */
		private fun passages(path: JourneyPath, point: WorldPoint, reach: Double): List<End> {
			val passages = ArrayList<End>()
			var best: End? = null
			for (index in 1..<path.worldPoints.size) {
				val (from, to) = path.worldPoints[index - 1] to path.worldPoints[index]
				val share = point.shareAlong(from, to)
				val nearest = from.towards(to, share)
				val end = End(path.lengthAt(index, share), point.x - nearest.x, point.y - nearest.y)
				if (end.distance <= reach) {
					if (end.distance < (best?.distance ?: Double.POSITIVE_INFINITY)) best = end
				} else {
					best?.let(passages::add)
					best = null
				}
			}
			best?.let(passages::add)
			return passages
		}
	}
}

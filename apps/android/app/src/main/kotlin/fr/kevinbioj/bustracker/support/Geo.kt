package fr.kevinbioj.bustracker.support

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.tan

private const val EARTH_CIRCUMFERENCE = 40_075_016.686
private const val METERS_PER_DEGREE = EARTH_CIRCUMFERENCE / 360

data class Coordinate(val latitude: Double, val longitude: Double) {
	/** Distance à vol d'oiseau, juste tant que les deux points sont voisins. */
	fun metersTo(other: Coordinate): Double {
		val (a, b) = world to other.world
		return hypot(b.x - a.x, b.y - a.y) * WorldPoint.metersPerUnit(latitude)
	}

	val world: WorldPoint
		get() = WorldPoint(
			x = (longitude + 180) / 360,
			y = 0.5 - ln(tan(PI / 4 + latitude.coerceIn(-85.05, 85.05) * PI / 360)) / (2 * PI),
		)

	fun offset(north: Double, east: Double) =
		Coordinate(latitude + north / METERS_PER_DEGREE, longitude + east / metersPerDegreeOfLongitude(latitude))
}

private fun metersPerDegreeOfLongitude(latitude: Double) = METERS_PER_DEGREE * max(0.01, cos(latitude * PI / 180))

/** Position sur le plan de Mercator, le monde entier y mesurant 1 de côté. */
data class WorldPoint(val x: Double, val y: Double) {
	val coordinate: Coordinate
		get() = Coordinate(latitude = 360 / PI * atan(exp((0.5 - y) * 2 * PI)) - 90, longitude = x * 360 - 180)

	companion object {
		fun metersPerUnit(latitude: Double): Double = EARTH_CIRCUMFERENCE * cos(latitude * PI / 180)
	}
}

data class Bounds(val south: Double, val west: Double, val north: Double, val east: Double) {
	/** Emprise agrandie d'une part de sa taille et d'une distance, sans sortir du globe. */
	fun expanded(ratio: Double, meters: Double): Bounds {
		val vertical = (north - south) * ratio + meters / METERS_PER_DEGREE
		val horizontal = (east - west) * ratio + meters / metersPerDegreeOfLongitude((north + south) / 2)
		return Bounds(
			max(-90.0, south - vertical), max(-180.0, west - horizontal),
			(north + vertical).coerceAtMost(90.0), (east + horizontal).coerceAtMost(180.0),
		)
	}
}

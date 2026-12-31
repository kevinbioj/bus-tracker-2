package fr.kevinbioj.bustracker.support

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.tan
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val EARTH_CIRCUMFERENCE = 40_075_016.686
private const val METERS_PER_DEGREE = EARTH_CIRCUMFERENCE / 360

data class Coordinate(val latitude: Double, val longitude: Double) {
	/** Distance à vol d'oiseau, juste tant que les deux points sont voisins. */
	fun metersTo(other: Coordinate): Double = world.distanceTo(other.world) * WorldPoint.metersPerUnit(latitude)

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

	fun distanceTo(other: WorldPoint): Double = hypot(other.x - x, other.y - y)

	fun towards(other: WorldPoint, share: Double) = WorldPoint(x + share * (other.x - x), y + share * (other.y - y))

	fun shareAlong(start: WorldPoint, end: WorldPoint): Double {
		val dx = end.x - start.x
		val dy = end.y - start.y
		val squared = dx * dx + dy * dy
		return if (squared == 0.0) 0.0 else (((x - start.x) * dx + (y - start.y) * dy) / squared).coerceIn(0.0, 1.0)
	}

	companion object {
		fun metersPerUnit(latitude: Double): Double = EARTH_CIRCUMFERENCE * cos(latitude * PI / 180)
	}
}

inline fun List<WorldPoint>.forEachProjection(
	point: WorldPoint,
	visit: (index: Int, share: Double, nearest: WorldPoint, distance: Double) -> Unit,
) {
	for (index in 1..<size) {
		val (start, end) = this[index - 1] to this[index]
		val share = point.shareAlong(start, end)
		val nearest = start.towards(end, share)
		visit(index, share, nearest, point.distanceTo(nearest))
	}
}

@Serializable
data class Bounds(
	@SerialName("swLat") val south: Double,
	@SerialName("swLon") val west: Double,
	@SerialName("neLat") val north: Double,
	@SerialName("neLon") val east: Double,
) {
	/** Les quatre côtés, aux noms que leur donnent l'API et le temps réel. */
	val sides: List<Pair<String, Double>> get() = listOf("swLat" to south, "swLon" to west, "neLat" to north, "neLon" to east)

	val corners: List<Coordinate> get() = listOf(Coordinate(south, west), Coordinate(north, east))

	fun expanded(ratio: Double, meters: Double): Bounds {
		val vertical = (north - south) * ratio + meters / METERS_PER_DEGREE
		val horizontal = (east - west) * ratio + meters / metersPerDegreeOfLongitude((north + south) / 2)
		return Bounds(
			(south - vertical).coerceAtLeast(WORLD.south), (west - horizontal).coerceAtLeast(WORLD.west),
			(north + vertical).coerceAtMost(WORLD.north), (east + horizontal).coerceAtMost(WORLD.east),
		)
	}

	companion object {
		val WORLD = Bounds(-90.0, -180.0, 90.0, 180.0)
	}
}

/** Vue de la carte. Les zooms sont ceux du site : un monde de 512 dp au zoom 0. */
data class Viewpoint(val center: Coordinate, val zoom: Double) {
	companion object {
		/** Dans l'ordre des adresses du site et de l'API ; nulle si les trois valeurs n'y sont pas. */
		fun ofLongitudeLatitudeZoom(values: List<Double>): Viewpoint? =
			values.takeIf { it.size == 3 }?.let { (longitude, latitude, zoom) -> Viewpoint(Coordinate(latitude, longitude), zoom) }
	}
}

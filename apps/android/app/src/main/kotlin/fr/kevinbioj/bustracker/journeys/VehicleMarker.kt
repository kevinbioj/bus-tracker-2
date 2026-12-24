package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.LineColors
import kotlinx.serialization.Serializable

@Serializable
data class VehicleMarker(
	val id: String,
	val lineNumber: String? = null,
	val vehicleNumber: String? = null,
	private val color: String? = null,
	private val fillColor: String? = null,
	private val position: Position,
) {
	@Serializable
	data class Position(
		val latitude: Double,
		val longitude: Double,
		val bearing: Double? = null,
		val type: PositionSource = PositionSource.COMPUTED,
	)

	val colors: LineColors get() = LineColors(fill = fillColor, text = color)
	val bearing: Double? get() = position.bearing
	val isLocated: Boolean get() = position.latitude != 0.0 && position.longitude != 0.0

	/** Propre à la course, mais stable d'une mise à jour à l'autre. */
	private val hash: UInt
		get() = id.encodeToByteArray().fold(2_166_136_261u) { hash, byte -> (hash xor byte.toUByte().toUInt()) * 16_777_619u }

	/** Départage les véhicules qui se recouvrent, toujours dans le même ordre. */
	val rank: Int get() = (hash % 200u).toInt()

	/** Un léger décalage garde distincts deux véhicules calculés au même point. */
	val coordinate: Coordinate
		get() {
			val coordinate = Coordinate(position.latitude, position.longitude)
			if (position.type != PositionSource.COMPUTED) return coordinate
			val hash = hash
			fun meters(bits: UInt) = (bits.toDouble() / 65_535 * 2 - 1) * 2.5
			return coordinate.offset(north = meters(hash and 0xFFFFu), east = meters(hash shr 16))
		}
}

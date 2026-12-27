package fr.kevinbioj.bustracker.stops

import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.support.Coordinate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StopPoint(
	val ref: String,
	val name: String? = null,
	private val latitude: Double,
	private val longitude: Double,
	val platformCode: String? = null,
	val code: String? = null,
	val mode: VehicleType? = null,
	val wheelchairBoarding: Boolean? = null,
	val lines: List<LineRef> = emptyList(),
) {
	@Serializable
	data class LineRef(val id: Int, val networkId: Int)

	val coordinate: Coordinate get() = Coordinate(latitude, longitude)
}

/**
 * Identifiant d'un quai. Une station n'est publiée que sous son réseau principal, alors que chaque course désigne ses
 * arrêts sous le sien : lui seul les rapproche.
 */
fun stopIdOf(ref: String): String = ref.substringAfter(":StopPoint:")

@Serializable
data class StopMarker(
	val ref: String,
	val name: String,
	private val latitude: Double,
	private val longitude: Double,
	val mode: VehicleType = VehicleType.UNKNOWN,
	val stopPoints: List<StopPoint> = emptyList(),
) {
	val coordinate: Coordinate get() = Coordinate(latitude, longitude)
}

@Serializable
enum class BoardDirection {
	@SerialName("departures") DEPARTURES,
	@SerialName("arrivals") ARRIVALS,
}

@Serializable
data class BoardKey(val ref: String, val direction: BoardDirection)

/** Prochains passages d'une station, ou d'un seul de ses quais. */
@Serializable
data class StopBoard(val stop: Stop, private val stopPointRef: String? = null, val departures: List<Departure>) {
	@Serializable
	data class Stop(
		val ref: String,
		val name: String,
		private val latitude: Double,
		private val longitude: Double,
		val mode: VehicleType = VehicleType.UNKNOWN,
		val networkIds: List<Int>,
		/** Vrai si la station publie aussi ses arrivées. */
		val arrivals: Boolean,
		val stopPoints: List<StopPoint>,
		val code: String? = null,
	) {
		val coordinate: Coordinate get() = Coordinate(latitude, longitude)
	}

	/** Le quai demandé ; nul si le tableau est celui de toute la station. */
	val stopPoint: StopPoint? get() = stop.stopPoints.firstOrNull { it.ref == stopPointRef }
	val name: String get() = stopPoint?.name ?: stop.name
	val coordinate: Coordinate get() = stopPoint?.coordinate ?: stop.coordinate

	/** Celui du quai demandé ou de la station elle-même, dont les quais ont chacun le leur. */
	val code: String? get() = if (stopPoint != null) stopPoint?.code else stop.code

	/** Ce que tous les quais décrits ont en commun ; nul s'ils diffèrent. */
	fun <T> shared(value: (StopPoint) -> T?): T? = (stopPoint?.let(::listOf) ?: stop.stopPoints).map(value).distinct().singleOrNull()
}

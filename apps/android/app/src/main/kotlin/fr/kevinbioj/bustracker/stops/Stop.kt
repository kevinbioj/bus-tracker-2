package fr.kevinbioj.bustracker.stops

import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.journeys.CallStatus
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Timestamp
import fr.kevinbioj.bustracker.support.naturalOrder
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

@Serializable
data class Departure(
	val stopName: String,
	val platformName: String? = null,
	val lineId: Int? = null,
	val lineNetworkId: Int? = null,
	val destination: String? = null,
	val originName: String? = null,
	val missionCode: String? = null,
	val journeyNumber: String? = null,
	val wheelchairAccessible: Boolean? = null,
	val aimedTime: Timestamp,
	val expectedTime: Timestamp? = null,
	val callStatus: CallStatus = CallStatus.SCHEDULED,
	val canceled: Boolean = false,
	val potentiallyCanceled: Boolean = false,
	val temporary: Boolean = false,
	val relocated: Boolean = false,
	val onDemand: String? = null,
	val realtime: Boolean = false,
	private val tracked: Boolean,
	private val journeyId: String? = null,
	val vehicleNumber: String? = null,
	val voitureNumber: String? = null,
	// Départs à proximité seulement.
	val stopAreaName: String? = null,
	val distance: Double? = null,
) {
	/** Course à retrouver sur la carte, quand son véhicule est suivi. */
	val trackedJourneyId: String? get() = journeyId.takeIf { tracked }
}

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
	) {
		val coordinate: Coordinate get() = Coordinate(latitude, longitude)
	}

	/** Le quai demandé ; nul si le tableau est celui de toute la station. */
	val stopPoint: StopPoint? get() = stop.stopPoints.firstOrNull { it.ref == stopPointRef }
	val name: String get() = stopPoint?.name ?: stop.name
	val coordinate: Coordinate get() = stopPoint?.coordinate ?: stop.coordinate

	/** Ceux de tous les quais décrits : à une station, chacun a souvent le sien. */
	val codes: List<String> get() = (stopPoint?.let(::listOf) ?: stop.stopPoints).mapNotNull { it.code }.distinct().sortedWith(naturalOrder)

	/** Ce que tous les quais décrits ont en commun ; nul s'ils diffèrent. */
	fun <T> shared(value: (StopPoint) -> T?): T? = (stopPoint?.let(::listOf) ?: stop.stopPoints).map(value).distinct().singleOrNull()
}

@Serializable
data class NearbyDepartures(val departures: List<Departure>)

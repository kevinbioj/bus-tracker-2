package fr.kevinbioj.bustracker.stops

import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.journeys.Call
import fr.kevinbioj.bustracker.journeys.CallStatus
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Timestamp
import java.time.Duration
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
	val stopRef: String,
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
	/** Course théorique, livrée seulement si personne ne la suit. */
	val journeyRef: String? = null,
	val serviceDate: String? = null,
	val vehicleNumber: String? = null,
	val voitureNumber: String? = null,
	// Départs à proximité seulement.
	val stopAreaRef: String? = null,
	val stopAreaName: String? = null,
	val distance: Double? = null,
) {
	/** Course à retrouver sur la carte, quand son véhicule est suivi. */
	val trackedJourneyId: String? get() = journeyId.takeIf { tracked }

	/** Heure à annoncer : celle du temps réel, à défaut celle de la fiche horaire. */
	val time: Timestamp get() = expectedTime ?: aimedTime

	/** Retard annoncé à l'arrêt, s'il a du temps réel. */
	val delay: Duration? get() = expectedTime?.let { Duration.between(aimedTime.instant, it.instant) }

	fun isSameJourney(other: Departure): Boolean =
		journeyRef == other.journeyRef && serviceDate == other.serviceDate && aimedTime == other.aimedTime

	/** Rang de cet arrêt dans la desserte de la course. */
	fun orderIn(calls: List<Call>): Int? {
		// Une boucle passe deux fois au même arrêt, que seule l'heure départage. Le quai du tableau et celui de la course
		// peuvent aussi venir de deux sources qui ne les référencent pas pareil.
		val candidates = calls.filter { it.stopRef == stopRef }.ifEmpty { calls.filter { it.stopName == stopName } }
		val call = candidates.firstOrNull { it.departure.aimed.instant == aimedTime.instant } ?: candidates.firstOrNull()
		return (call ?: calls.firstOrNull { it.departure.best.instant >= time.instant })?.stopOrder
	}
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

@Serializable
data class NearbyDepartures(val departures: List<Departure>)

package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Timestamp
import fr.kevinbioj.bustracker.support.string
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
data class Call(
	private val aimedTime: Timestamp,
	private val expectedTime: Timestamp? = null,
	private val aimedArrivalTime: Timestamp? = null,
	private val expectedArrivalTime: Timestamp? = null,
	val stopRef: String,
	val stopName: String,
	/** Code destiné aux voyageurs, si le réseau en publie. */
	val stopCode: String? = null,
	val stopOrder: Int,
	private val latitude: Double? = null,
	private val longitude: Double? = null,
	val platformName: String? = null,
	val distanceTraveled: Double? = null,
	private val callStatus: CallStatus = CallStatus.SCHEDULED,
	private val flags: List<String> = emptyList(),
) {
	class Time(val aimed: Timestamp, val expected: Timestamp?) {
		val best: Timestamp get() = expected ?: aimed
	}

	/** Au dernier arrêt, qui n'a pas de départ, c'est l'heure d'arrivée. */
	val departure: Time get() = Time(aimedTime, expectedTime)

	/**
	 * Publiée seulement si elle diffère du départ ; elle ne se compare qu'à un départ de même nature, théorique ou
	 * temps réel.
	 */
	val arrival: Time?
		get() {
			if (aimedArrivalTime == null || (expectedArrivalTime == null) != (expectedTime == null)) return null
			return Time(aimedArrivalTime, expectedArrivalTime).takeIf { it.best.instant <= departure.best.instant }
		}

	/**
	 * L'horaire théorique y prévoit un arrêt : l'heure d'arrivée y compte autant que celle de départ. Une arrivée qui n'en
	 * diffère qu'en temps réel, elle, n'est qu'une avance à résorber.
	 */
	val hasPlannedDwell: Boolean get() = aimedArrivalTime != null && aimedArrivalTime.instant != aimedTime.instant

	fun delayedBy(delay: Duration): Call = copy(expectedTime = aimedTime + delay, expectedArrivalTime = aimedArrivalTime?.plus(delay))

	/** Un flux oublie souvent un arrêt sitôt desservi : son heure réelle, une fois passée, reste acquise. */
	fun recalling(known: Call?, now: Instant): Call {
		val time = known?.expectedTime?.takeIf { it.instant <= now }
		return if (expectedTime == null && time != null) copy(expectedTime = time) else this
	}

	val coordinate: Coordinate?
		get() = if (latitude != null && longitude != null) Coordinate(latitude, longitude) else null

	/** Une course ajoutée n'a que des passages supplémentaires : aucun ne mérite d'être signalé. */
	fun statusIn(isAddedJourney: Boolean): CallStatus =
		if (isAddedJourney && callStatus == CallStatus.UNSCHEDULED) CallStatus.SCHEDULED else callStatus

	/** Même règle que `getCallOnDemand` dans `libraries/contracts`. */
	val onDemand: OnDemand? get() = if ("PHONE_PICKUP" in flags) OnDemand.PHONE else if ("DRIVER_PICKUP" in flags) OnDemand.DRIVER else null
	val isPickupOnly: Boolean get() = "NO_DROP_OFF" in flags && "NO_PICKUP" !in flags
	val isDropOffOnly: Boolean get() = "NO_PICKUP" in flags && "NO_DROP_OFF" !in flags
}

/** Les providers ne disent pas mieux : `COMPUTED` couvre l'estimé comme le théorique, que [PositionKind] distingue. */
enum class PositionSource { GPS, COMPUTED }

enum class Occupancy { LOW, MEDIUM, HIGH, NO_PASSENGERS }

enum class AirConditioning { PRESENT, OUT_OF_SERVICE, ABSENT }

@Serializable
data class Journey(
	val id: String,
	val lineId: Int? = null,
	val networkId: Int,
	private val destination: String? = null,
	/** Seulement les arrêts à venir. */
	val calls: List<Call> = emptyList(),
	/** Arrêts déjà desservis dont le serveur sait plus que l'horaire théorique, à la dernière heure qui en était annoncée. */
	private val passedCalls: List<Call> = emptyList(),
	private val journeyRef: String? = null,
	private val serviceDate: String? = null,
	val position: Position,
	val occupancy: Occupancy? = null,
	val pathRef: String? = null,
	val isAdded: Boolean = false,
	val vehicle: Vehicle? = null,
	val missionCode: String? = null,
	val voitureNumber: String? = null,
	val wheelchairAccessible: Boolean? = null,
	val bikesAllowed: Boolean? = null,
	@Serializable(with = LossyGirouette::class) val girouette: Girouette? = null,
) {
	@Serializable
	data class Position(
		private val latitude: Double,
		private val longitude: Double,
		/** Cap, en degrés depuis le nord. */
		val bearing: Double? = null,
		val type: PositionSource = PositionSource.COMPUTED,
		val distanceTraveled: Double? = null,
		val recordedAt: Timestamp,
	) {
		val coordinate: Coordinate get() = Coordinate(latitude, longitude)
	}

	@Serializable
	data class Vehicle(
		val id: Int? = null,
		val number: String,
		val type: VehicleType? = null,
		val designation: String? = null,
		val airConditioning: AirConditioning? = null,
		val usbPorts: Boolean? = null,
	)

	/** Nulle pour une course ajoutée, que l'horaire théorique ignore. */
	val date: JourneyDate? get() = if (isAdded) null else JourneyDate.of(journeyRef, serviceDate)

	/**
	 * Tous les arrêts déjà desservis : l'horaire théorique entier, [scheduled], complète ce qu'en sait le serveur. Rien tant
	 * qu'il manque, pour ne pas montrer une desserte à trous ; une course ajoutée n'en a pas.
	 */
	fun pastCalls(scheduled: List<Call>): List<Call> {
		val next = calls.firstOrNull() ?: return emptyList()
		if (scheduled.isEmpty() && !isAdded) return emptyList()
		return (passedCalls + scheduled).distinctBy { it.stopOrder }.filter { it.stopOrder < next.stopOrder }.sortedBy { it.stopOrder }
	}

	val headsign: String get() = destination ?: calls.lastOrNull()?.stopName ?: string(R.string.unknown_destination)

	/** Même règle que `getVehicleJourneyPositionType` dans `libraries/contracts`. */
	val positionKind: PositionKind
		get() = when {
			position.type == PositionSource.GPS -> PositionKind.GPS
			isAdded -> PositionKind.ESTIMATED
			calls.any { it.statusIn(isAdded) != CallStatus.UNSCHEDULED && it.departure.expected != null } -> PositionKind.ESTIMATED
			else -> PositionKind.SCHEDULED
		}
}

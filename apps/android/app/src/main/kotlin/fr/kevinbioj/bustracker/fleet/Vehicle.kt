package fr.kevinbioj.bustracker.fleet

import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.Operator
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.journeys.CallStatus
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.Timestamp
import fr.kevinbioj.bustracker.support.day
import fr.kevinbioj.bustracker.support.naturalOrder
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable

@Serializable
data class Vehicle(
	val id: Int,
	val networkId: Int,
	val operator: Operator? = null,
	val operatorId: Int? = null,
	val number: String,
	val type: VehicleType = VehicleType.UNKNOWN,
	val designation: String? = null,
	val tcId: Int? = null,
	private val archivedAt: Timestamp? = null,
	val activity: Activity,
	val activeMonths: List<String> = emptyList(),
) {
	@Serializable
	data class Activity(
		val status: String,
		val since: Timestamp? = null,
		val lineId: Int? = null,
		/** Course à retrouver sur la carte. */
		val markerId: String? = null,
		val position: Position? = null,
	) {
		@Serializable
		data class Position(private val latitude: Double, private val longitude: Double) {
			val coordinate: Coordinate get() = Coordinate(latitude, longitude)
		}
	}

	val isOnline: Boolean get() = activity.status == "online"
	val isArchived: Boolean get() = archivedAt != null

	fun archivedLabel(zone: ZoneId): String? = archivedAt?.let { "Archivé le ${it.instant.day(zone)}" }

	companion object {
		val order: Comparator<Vehicle> = compareBy(naturalOrder) { it.number }

		val activityOrder: Comparator<Vehicle> =
			compareByDescending<Vehicle> { it.isOnline }.thenByDescending { it.activity.since?.instant ?: Instant.MIN }.then(order)
	}
}

@Serializable
data class VehicleTimeline(val timeline: List<Day>) {
	@Serializable
	data class Day(val date: String, val activities: List<LineActivity>)

	val lineIds: Set<Int> get() = timeline.flatMap { it.activities }.map { it.lineId }.toSet()
}

@Serializable
data class LineActivity(val lineId: Int, val startedAt: Timestamp, val updatedAt: Timestamp) {
	/** Le serveur ne clôt pas une activité : elle l'est quand elle cesse d'être mise à jour. */
	val isOngoing: Boolean get() = Duration.between(updatedAt.instant, Instant.now()).seconds < 600
}

@Serializable
data class JourneyActivity(
	val id: Int,
	val lineId: Int,
	val direction: String? = null,
	val voitureNumber: String? = null,
	val origin: Endpoint,
	val terminus: Endpoint,
	val startedAt: Timestamp,
	val updatedAt: Timestamp,
	val ongoing: Boolean,
	val hasCalls: Boolean = false,
	val calls: List<ObservedCall> = emptyList(),
) {
	@Serializable
	data class Endpoint(val name: String? = null, val aimedTime: Timestamp? = null)

	@Serializable
	data class ObservedCall(
		val order: Int,
		val stopName: String,
		val callStatus: CallStatus = CallStatus.SCHEDULED,
		val aimedTime: Timestamp,
		val realTime: Timestamp? = null,
	)
}

@Serializable
data class VehicleDay(
	val date: String,
	val activeDays: List<String>,
	val journeys: List<JourneyActivity>,
	val lineActivities: List<LineActivity>,
) {
	val lineIds: Set<Int> get() = (journeys.map { it.lineId } + lineActivities.map { it.lineId }).toSet()
}

@Serializable
data class LineAssignments(val activeDays: List<String>, val vehicles: List<Assignment>) {
	@Serializable
	data class Assignment(
		val id: Int,
		val number: String,
		val designation: String? = null,
		val activities: List<Range>,
	) {
		@Serializable
		data class Range(val startedAt: Timestamp, val endedAt: Timestamp? = null)
	}
}

@Serializable
data class NetworkNote(val id: Int, val title: String, val content: String? = null)

/** La SNCF ne type pas ses véhicules : c'est alors la ligne qui dit qu'il s'agit d'un train. */
fun vehicleTitle(number: String, type: VehicleType?, line: Line?): String =
	if (type == VehicleType.RAIL || line?.type == VehicleType.RAIL) "Train $number" else "Véhicule n°$number"

object FleetEndpoints {
	fun vehicle(id: Int) = Endpoint.of<Vehicle>("vehicles", id)

	fun vehiclesOfNetwork(id: Int) = Endpoint.of<List<Vehicle>>("vehicles", query = listOf("networkId" to id))

	fun onlineVehicles(lineId: Int) = Endpoint.of<List<Vehicle>>("lines", lineId, "online-vehicles")

	/** Sans date, le dernier jour d'activité du véhicule. */
	fun vehicleDay(id: Int, date: String?) = Endpoint.of<VehicleDay>("vehicles", id, "day", query = listOfNotNull(date?.let { "date" to it }))

	fun vehicleTimeline(id: Int, month: String) = Endpoint.of<VehicleTimeline>("vehicles", id, "activities", query = listOf("month" to month))

	fun journeyActivity(id: Int) = Endpoint.of<JourneyActivity>("journey-activities", id)

	fun lineAssignments(id: Int, date: String) =
		Endpoint.of<LineAssignments>("lines", id, "vehicle-assignments", query = listOf("date" to date))

	fun notes(networkId: Int) = Endpoint.of<List<NetworkNote>>("networks", networkId, "notes")
}

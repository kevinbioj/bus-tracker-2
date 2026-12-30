package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.alerts.ServiceAlerts
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.stops.isSkipped
import fr.kevinbioj.bustracker.support.Endpoint
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
data class JourneyCalls(val calls: List<Call> = emptyList(), val fares: JourneyFares? = null)

/** Course d'une date donnée, telle que l'horaire théorique la désigne. */
data class JourneyDate(private val journeyRef: String, private val serviceDate: String) {
	private val query get() = listOf("journeyRef" to journeyRef, "serviceDate" to serviceDate)

	/** Desserte théorique entière. L'arrêt, station ou quai de la course, dit au serveur à quelle source la demander. */
	fun scheduledCalls(stopRef: String): Endpoint<JourneyCalls> =
		Endpoint.of("stops", stopRef, "journey-calls", query = query)

	fun alerts(lineId: Int, direction: String?): Endpoint<ServiceAlerts> =
		Endpoint.of("lines", lineId, "journey-alerts", query = query + listOfNotNull(direction?.let { "direction" to it }))

	companion object {
		fun of(journeyRef: String?, serviceDate: String?): JourneyDate? =
			if (journeyRef == null || serviceDate == null) null else JourneyDate(journeyRef, serviceDate)
	}
}

/** Desserte théorique d'une course que personne ne suit, demandée à la station ou au quai d'où elle part ; nulle si l'API ne désigne pas la course. */
fun Departure.scheduledCalls(stopRef: String): Endpoint<JourneyCalls>? = JourneyDate.of(journeyRef, serviceDate)?.scheduledCalls(stopRef)

fun Departure.alerts(): Endpoint<ServiceAlerts>? = lineId?.let { JourneyDate.of(journeyRef, serviceDate)?.alerts(it, direction) }

fun Departure.isSameJourney(other: Departure): Boolean =
	journeyRef == other.journeyRef && serviceDate == other.serviceDate && aimedTime == other.aimedTime

/** Rang, dans la desserte de la course, de l'arrêt où passe ce départ. */
fun Departure.orderIn(calls: List<Call>): Int? {
	// Une boucle passe deux fois au même arrêt, que seule l'heure départage. Le quai du tableau et celui de la course
	// peuvent aussi venir de deux sources qui ne les référencent pas pareil.
	val candidates = calls.filter { it.stopRef == stopRef }.ifEmpty { calls.filter { it.stopName == stopName } }
	val call = candidates.firstOrNull { it.departure.aimed.instant == aimedTime.instant } ?: candidates.firstOrNull()
	return (call ?: calls.firstOrNull { it.departure.best.instant >= time.instant })?.stopOrder
}

/**
 * Desserte théorique telle que l'annonce ce départ, à l'arrêt de rang [boardingOrder] : le retard qu'on y connaît vaut
 * pour les suivants, comme dans le GTFS-RT, mais pas pour ceux d'avant. L'heure réelle que l'API donne pour un arrêt prime
 * sur lui.
 */
fun List<Call>.announcedBy(departure: Departure, boardingOrder: Int?): List<Call> {
	val delay = departure.expectedTime?.let { Duration.between(departure.aimedTime.instant, it.instant) }
	return map { call ->
		val isDelayed = delay != null && call.departure.expected == null && call.stopOrder >= (boardingOrder ?: 0)
		val isSkipped = departure.canceled || departure.isSkipped && call.stopOrder == boardingOrder
		call.let { if (isDelayed) it.delayedBy(delay) else it }.let { if (isSkipped) it.copy(callStatus = CallStatus.SKIPPED) else it }
	}
}

fun List<Call>.recalling(known: List<Call>, now: Instant = Instant.now()): List<Call> {
	val knownCalls = known.associateBy { it.stopOrder }
	return map { it.recalling(knownCalls[it.stopOrder], now) }
}

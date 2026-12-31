package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.alerts.ServiceAlerts
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.stops.isSkipped
import fr.kevinbioj.bustracker.support.Endpoint
import java.time.Duration

fun Departure.alerts(): Endpoint<ServiceAlerts>? = lineId?.let { date?.alerts(it, direction) }

fun Departure.isSameJourney(other: Departure): Boolean = date == other.date && aimedTime == other.aimedTime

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

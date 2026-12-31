package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.alerts.ServiceAlerts
import fr.kevinbioj.bustracker.catalog.Direction
import fr.kevinbioj.bustracker.support.Endpoint
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
data class JourneyCalls(val calls: List<Call> = emptyList(), val fares: JourneyFares? = null)

data class JourneyDate(private val journeyRef: String, private val serviceDate: String) {
	private val query get() = listOf("journeyRef" to journeyRef, "serviceDate" to serviceDate)

	/** Desserte théorique entière. L'arrêt, station ou quai de la course, dit au serveur à quelle source la demander. */
	fun scheduledCalls(stopRef: String): Endpoint<JourneyCalls> =
		Endpoint.of("stops", stopRef, "journey-calls", query = query)

	fun alerts(lineId: Int, direction: Direction?): Endpoint<ServiceAlerts> =
		Endpoint.of("lines", lineId, "journey-alerts", query = query + listOfNotNull(direction?.let { "direction" to it }))

	companion object {
		fun of(journeyRef: String?, serviceDate: String?): JourneyDate? =
			if (journeyRef == null || serviceDate == null) null else JourneyDate(journeyRef, serviceDate)
	}
}

fun List<Call>.recalling(known: List<Call>, now: Instant = Instant.now()): List<Call> {
	val knownCalls = known.associateBy { it.stopOrder }
	return map { it.recalling(knownCalls[it.stopOrder], now) }
}

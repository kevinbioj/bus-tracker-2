package fr.kevinbioj.bustracker.realtime

import fr.kevinbioj.bustracker.alerts.ServiceAlert
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.journeys.EncodedJourneyPaths
import fr.kevinbioj.bustracker.journeys.EncodedLinePath
import fr.kevinbioj.bustracker.journeys.Journey
import fr.kevinbioj.bustracker.journeys.VehicleMarker
import fr.kevinbioj.bustracker.stops.BoardDirection
import fr.kevinbioj.bustracker.stops.NearbyDepartures
import fr.kevinbioj.bustracker.stops.StopBoard
import fr.kevinbioj.bustracker.stops.StopMarker
import kotlinx.serialization.Serializable

/** Messages de `libraries/contracts/src/realtime.ts`. */
@Serializable
data class ServerMessage(
	val type: String,
	val version: Int? = null,
	val markers: Changes<VehicleMarker>? = null,
	val journey: JourneyUpdate? = null,
	val journeyAlerts: JourneyAlerts? = null,
	val journeyPaths: JourneyPaths? = null,
	val lines: List<LineUpdate> = emptyList(),
	val linePaths: List<LinePath> = emptyList(),
	val lineAlerts: List<LineAlerts> = emptyList(),
	val stops: Changes<StopMarker>? = null,
	val stopDepartures: StopDepartures? = null,
	val stopAlerts: StopAlerts? = null,
	val nearbyDepartures: Nearby? = null,
) {
	/** Différences depuis l'envoi précédent ; [seq] rappelle la demande à laquelle elles répondent. */
	@Serializable
	data class Changes<T>(val seq: Int, val upsert: List<T>, val remove: List<String>)

	@Serializable
	data class JourneyUpdate(val id: String, val details: Journey? = null)

	@Serializable
	data class JourneyAlerts(val journeyId: String, val items: List<ServiceAlert>)

	@Serializable
	data class JourneyPaths(val journeyId: String, val paths: EncodedJourneyPaths? = null)

	@Serializable
	data class LineUpdate(val line: Line? = null)

	@Serializable
	data class LinePath(val lineId: Int, val path: EncodedLinePath? = null)

	@Serializable
	data class LineAlerts(val lineId: Int, val items: List<ServiceAlert>)

	@Serializable
	data class StopDepartures(val ref: String, val direction: BoardDirection, val departures: StopBoard? = null)

	@Serializable
	data class StopAlerts(val ref: String, val items: List<ServiceAlert>)

	@Serializable
	data class Nearby(val latitude: Double, val longitude: Double, val departures: NearbyDepartures? = null)
}

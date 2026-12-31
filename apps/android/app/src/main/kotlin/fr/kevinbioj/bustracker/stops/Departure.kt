package fr.kevinbioj.bustracker.stops

import androidx.compose.ui.graphics.Color
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.catalog.Direction
import fr.kevinbioj.bustracker.journeys.CallStatus
import fr.kevinbioj.bustracker.journeys.JourneyDate
import fr.kevinbioj.bustracker.journeys.OnDemand
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.Timestamp
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Palette
import fr.kevinbioj.bustracker.ui.palette
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
data class Departure(
	val stopRef: String,
	val stopName: String,
	val platformName: String? = null,
	val lineId: Int? = null,
	val lineNetworkId: Int? = null,
	val direction: Direction? = null,
	val destination: String? = null,
	val originName: String? = null,
	val missionCode: String? = null,
	val journeyNumber: String? = null,
	val wheelchairAccessible: Boolean? = null,
	val bikesAllowed: Boolean? = null,
	val aimedTime: Timestamp,
	val expectedTime: Timestamp? = null,
	val callStatus: CallStatus = CallStatus.SCHEDULED,
	val canceled: Boolean = false,
	val potentiallyCanceled: Boolean = false,
	val temporary: Boolean = false,
	val relocated: Boolean = false,
	val onDemand: OnDemand? = null,
	private val tracked: Boolean,
	private val journeyId: String? = null,
	/** Course théorique, livrée seulement si personne ne la suit. */
	private val journeyRef: String? = null,
	private val serviceDate: String? = null,
	val vehicleNumber: String? = null,
	val voitureNumber: String? = null,
	// Départs à proximité seulement.
	val stopAreaRef: String? = null,
	val stopAreaName: String? = null,
	val distance: Double? = null,
) {
	val trackedJourneyId: String? get() = journeyId.takeIf { tracked }

	val date: JourneyDate? get() = JourneyDate.of(journeyRef, serviceDate)

	val time: Timestamp get() = if (isSkipped) aimedTime else expectedTime ?: aimedTime

	val headsign: String get() = destination ?: stopName
}

val Departure.isSkipped: Boolean get() = callStatus == CallStatus.SKIPPED
private val Departure.isDoubtful: Boolean get() = !isSkipped && potentiallyCanceled
val Departure.isRealtime: Boolean get() = !isSkipped && expectedTime != null

fun Departure.timeLabel(format: TimeFormat, now: Instant): String =
	time.label(if (isSkipped) TimeFormat.ABSOLUTE else format, now)

fun Departure.accent(palette: Palette, neutral: Color): Color =
	if (isDoubtful) palette.doubtful else callStatus.color(isRealtime, palette, neutral)

fun Departure.note(onPlatform: Boolean = false): String? = when {
	isSkipped -> if (canceled) string(R.string.trip_cancelled) else string(R.string.stop_not_served)
	isDoubtful -> string(R.string.possibly_cancelled)
	temporary -> if (relocated && !onPlatform) string(R.string.stop_moved) else string(R.string.temporary_stop)
	else -> null
}

fun Departure.noteColor(palette: Palette): Color = when {
	isSkipped -> palette.cancelled
	isDoubtful -> palette.doubtful
	else -> palette.extraCall
}

/** Sous la destination d'une course, un arrêt supprimé ou déplacé semblerait la concerner tout entière. */
val Departure.journeyNote: String?
	get() {
		val concernsStopOnly = if (isSkipped) !canceled else relocated && !isDoubtful
		return if (concernsStopOnly) null else note()
	}

@Serializable
data class NearbyDepartures(val departures: List<Departure>) {
	companion object {
		fun endpoint(center: Coordinate): Endpoint<NearbyDepartures> =
			Endpoint.of("stops", "nearby", query = listOf("latitude" to center.latitude, "longitude" to center.longitude))
	}
}

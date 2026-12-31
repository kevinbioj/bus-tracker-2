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
import fr.kevinbioj.bustracker.support.TimeText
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
val Departure.isRealtime: Boolean get() = !isSkipped && expectedTime != null

fun Departure.timeLabel(format: TimeFormat, now: Instant): TimeText =
	time.label(if (isSkipped) TimeFormat.ABSOLUTE else format, now)

private enum class Notice { CANCELED, NOT_SERVED, DOUBTFUL, RELOCATED, TEMPORARY }

private val Departure.notice: Notice?
	get() = when {
		isSkipped -> if (canceled) Notice.CANCELED else Notice.NOT_SERVED
		potentiallyCanceled -> Notice.DOUBTFUL
		temporary -> if (relocated) Notice.RELOCATED else Notice.TEMPORARY
		else -> null
	}

fun Departure.accent(palette: Palette, neutral: Color): Color =
	if (notice == Notice.DOUBTFUL) palette.doubtful else callStatus.color(isRealtime, palette, neutral)

fun Departure.note(onPlatform: Boolean = false): String? = when (notice) {
	Notice.CANCELED -> string(R.string.trip_cancelled)
	Notice.NOT_SERVED -> string(R.string.stop_not_served)
	Notice.DOUBTFUL -> string(R.string.possibly_cancelled)
	Notice.RELOCATED -> if (onPlatform) string(R.string.temporary_stop) else string(R.string.stop_moved)
	Notice.TEMPORARY -> string(R.string.temporary_stop)
	null -> null
}

fun Departure.noteColor(palette: Palette): Color = when (notice) {
	Notice.CANCELED, Notice.NOT_SERVED -> palette.cancelled
	Notice.DOUBTFUL -> palette.doubtful
	Notice.RELOCATED, Notice.TEMPORARY, null -> palette.extraCall
}

/** Sous la destination d'une course, un arrêt supprimé ou déplacé semblerait la concerner tout entière. */
val Departure.journeyNote: String?
	get() = when (notice) {
		Notice.NOT_SERVED, Notice.RELOCATED -> null
		Notice.CANCELED, Notice.DOUBTFUL, Notice.TEMPORARY, null -> note()
	}

@Serializable
data class NearbyDepartures(val departures: List<Departure>) {
	companion object {
		fun endpoint(center: Coordinate): Endpoint<NearbyDepartures> =
			Endpoint.of("stops", "nearby", query = listOf("latitude" to center.latitude, "longitude" to center.longitude))
	}
}

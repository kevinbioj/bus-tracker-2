package fr.kevinbioj.bustracker.journeys

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.minutesBetween
import fr.kevinbioj.bustracker.support.plural
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.scheme
import java.time.Instant

class CallState(
	val call: Call,
	private val lineType: VehicleType?,
	private val isAdded: Boolean = false,
	private val isJourneyCanceled: Boolean = false,
	/** Le temps restant avant un arrêt déjà desservi ne voudrait rien dire : seule son heure s'affiche. */
	private val isPast: Boolean = false,
	/** Prochain arrêt de la course, ou celui où elle stationne. */
	private val isCurrent: Boolean = false,
	val isLast: Boolean,
	/** Arrêt où l'on monte : seule l'heure de départ y compte. */
	private val isBoarding: Boolean = false,
	private val now: Instant,
) {
	val status: CallStatus get() = call.statusIn(isAdded)
	val isSkipped: Boolean get() = status == CallStatus.SKIPPED
	val isEmphasized: Boolean get() = isBoarding || isLast

	private val isDwelling: Boolean
		get() {
			if (!isCurrent || isSkipped) return false
			val arrival = call.arrival?.best?.instant ?: return false
			val departure = call.departure.best.instant
			return arrival < departure && now in arrival..departure
		}

	/**
	 * Le départ fait foi : arriver avant son heure de départ n'est pas une avance. Là où l'horaire prévoit un arrêt, c'est
	 * d'abord l'arrivée qu'on attend.
	 */
	private val time: Call.Time
		get() = call.arrival?.takeIf { !isBoarding && call.hasPlannedDwell && now < it.best.instant } ?: call.departure

	private val upcomingDwell: String?
		get() {
			val arrival = call.arrival?.best?.instant?.takeIf { call.hasPlannedDwell && now < it } ?: return null
			return minutes(arrival, call.departure.best.instant)?.let { plural(R.plurals.dwell_minutes, it) }
		}

	private fun minutes(start: Instant, end: Instant): Int? = minutesBetween(start, end).toInt().takeIf { it >= 1 }

	val isRealtime: Boolean get() = !isSkipped && call.departure.expected != null

	fun label(format: TimeFormat): String =
		if (isSkipped) time.aimed.localTime else time.best.label(if (isPast) TimeFormat.ABSOLUTE else format, now, imminent = string(R.string.due))

	private val dwellPlace: String
		get() = when (lineType) {
			VehicleType.RAIL, VehicleType.SUBWAY -> string(R.string.at_platform)
			VehicleType.FERRY -> string(R.string.at_pier)
			VehicleType.TRAMWAY, VehicleType.FUNICULAR -> string(R.string.at_quay)
			VehicleType.BUS, VehicleType.TROLLEY, VehicleType.COACH, VehicleType.GONDOLA, VehicleType.UNKNOWN, null -> string(R.string.at_stop)
		}

	val note: String?
		get() = when {
			isDwelling && !call.hasPlannedDwell -> dwellPlace
			isDwelling -> minutes(now, call.departure.best.instant)?.let { plural(R.plurals.dwelling_departing_in, it, dwellPlace, it) }
				?: string(R.string.dwelling_departing_now, dwellPlace)
			isSkipped -> if (isJourneyCanceled) null else string(R.string.stop_not_served)
			status == CallStatus.UNSCHEDULED -> string(R.string.additional_stop)
			else -> upcomingDwell
		}

	/** Minutes de retard, négatives en cas d'avance. */
	val delay: Long?
		get() {
			if (status != CallStatus.SCHEDULED || isAdded) return null
			return time.expected?.let { minutesBetween(time.aimed.instant, it.instant) }?.takeIf { it != 0L }
		}

	val accent: Color @Composable get() = status.color(isRealtime = isAdded || time.expected != null, palette, scheme.onSurface)

	val flag: Pair<ImageVector, String>?
		get() {
			val onDemand = call.onDemand.takeUnless { isLast }
			return when {
				onDemand != null -> onDemand.symbol to onDemand.label
				call.isPickupOnly -> Symbols.pickupOnly to string(R.string.pickup_only)
				call.isDropOffOnly -> Symbols.dropOffOnly to string(R.string.drop_off_only)
				else -> null
			}
		}
}

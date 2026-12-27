package fr.kevinbioj.bustracker.journeys

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.minutesBetween
import fr.kevinbioj.bustracker.ui.Symbols
import java.time.Instant

/** Arrêt d'une desserte, tel qu'il se présente à l'instant [now]. */
class CallState(
	val call: Call,
	private val isAdded: Boolean,
	/** Prochain arrêt de la course, ou celui où elle stationne. */
	val isCurrent: Boolean,
	val isLast: Boolean,
	/** Arrêt où l'on monte : seule l'heure de départ y compte. */
	private val isBoarding: Boolean = false,
	/**
	 * Déjà desservi, ou en amont de l'arrêt où l'on monte : le vert annonce un passage à attendre, seules les ondes disent
	 * encore que l'heure est réelle.
	 */
	private val isPast: Boolean = false,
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

	/** À quai, c'est le départ qui compte : être arrivé avant son heure de départ n'est pas une avance. */
	private val time: Call.Time get() = call.arrival.takeUnless { isDwelling || isBoarding } ?: call.departure

	fun isAbsolute(format: TimeFormat): Boolean = format.isAbsolute(time.best.instant, now)

	fun label(format: TimeFormat): String =
		if (isSkipped && !isAbsolute(format)) "Supprimé" else time.best.label(format, now, imminent = "Imminent")

	val note: String?
		get() = when {
			isDwelling -> "À quai"
			isSkipped -> "Arrêt non desservi"
			status == CallStatus.UNSCHEDULED -> "Desserte supplémentaire"
			else -> null
		}

	/** Minutes de retard, négatives en cas d'avance. */
	val delay: Long?
		get() {
			if (status != CallStatus.SCHEDULED || isAdded) return null
			return time.expected?.let { minutesBetween(time.aimed.instant, it.instant) }?.takeIf { it != 0L }
		}

	val accent: Color @Composable get() = status.color(isRealtime = !isPast && (isAdded || time.expected != null))

	/** Pictogramme et ce qu'il signifie. */
	val flag: Pair<ImageVector, String>?
		get() {
			val onDemand = call.onDemand.takeUnless { isLast }
			return when {
				onDemand != null -> onDemand.symbol to onDemand.label
				call.isPickupOnly -> Symbols.pickupOnly to "Montée uniquement"
				call.isDropOffOnly -> Symbols.dropOffOnly to "Descente uniquement"
				else -> null
			}
		}
}

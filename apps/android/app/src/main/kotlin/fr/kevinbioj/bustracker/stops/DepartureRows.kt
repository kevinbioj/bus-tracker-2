package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Catalog
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.journeys.CallStatus
import fr.kevinbioj.bustracker.journeys.PlatformBadge
import fr.kevinbioj.bustracker.journeys.RealtimeMark
import fr.kevinbioj.bustracker.ui.PlainSeparator
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

/** [onPlatform] : ce sont ceux d'un seul quai, et non de toute la station. */
fun LazyListScope.departures(
	departures: List<Departure>, catalog: Catalog, now: Instant, isArrivals: Boolean = false, onPlatform: Boolean = false,
	/** Station ou quai du tableau ; sans lui, chaque départ vient de sa propre station. */
	stopRef: String? = null,
) {
	// Sans sa ligne, un passage n'aurait qu'un « ? » pour pictogramme.
	val rows = departures.mapNotNull { departure -> catalog.line(departure.lineId)?.let { departure to it } }
	itemsIndexed(rows) { index, (departure, line) ->
		val navigate = LocalNavigate.current
		val trackedId = departure.trackedJourneyId
		val link = when {
			trackedId != null -> Modifier.tappable("Localise le véhicule sur la carte") { navigate(Route.Journey(trackedId)) }
			departure.hasCalls -> Modifier.tappable("Affiche la desserte") {
				navigate(Route.ScheduledJourney(stopRef ?: departure.stopAreaRef ?: departure.stopRef, departure))
			}
			else -> Modifier
		}
		Column(link) {
			PlainSeparator(54.dp)
			DepartureRow(departure, line, now, isArrivals, onPlatform)
			if (index == rows.lastIndex) PlainSeparator(54.dp)
		}
	}
}

private val Departure.hasCalls: Boolean get() = journeyRef != null && serviceDate != null
val Departure.isSkipped: Boolean get() = callStatus == CallStatus.SKIPPED
private val Departure.isDoubtful: Boolean get() = !isSkipped && potentiallyCanceled
private val Departure.isRealtime: Boolean get() = expectedTime != null || isSkipped && realtime
val Departure.accent: Color @Composable get() = if (isDoubtful) palette.doubtful else callStatus.color(isRealtime)

/** [onPlatform] : le lecteur regarde déjà le quai concerné. */
fun Departure.note(onPlatform: Boolean = false): String? = when {
	isSkipped -> if (canceled) "Course supprimée" else "Arrêt non desservi"
	isDoubtful -> "Potentiellement supprimée"
	temporary -> if (relocated && !onPlatform) "Arrêt déplacé" else "Arrêt provisoire"
	else -> null
}

@Composable
private fun DepartureRow(departure: Departure, line: Line, now: Instant, isArrivals: Boolean, onPlatform: Boolean) {
	val settings = LocalModel.current.settings
	val isSkipped = departure.isSkipped
	val accent = departure.accent
	val note = departure.note(onPlatform)
	val aimedTime = departure.aimedTime.localTime.takeIf { departure.expectedTime != null && it != departure.expectedTime.localTime }
	val subtitle = listOfNotNull(
		departure.stopAreaName,
		departure.distance?.let(::distanceLabel),
		departure.journeyNumber,
		departure.vehicleNumber?.takeIf { settings.showVehicleNumber }?.let { "n°$it" },
		departure.voitureNumber.takeIf { settings.showVoitureNumber },
	).joinToString(" · ")

	Row(
		Modifier.fillMaxWidth().defaultMinSize(minHeight = 50.dp).padding(horizontal = 16.dp, vertical = 5.dp),
		Arrangement.spacedBy(9.dp),
		Alignment.CenterVertically,
	) {
		LineBadge(line, 30.dp, 76.dp)
		Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
			departure.missionCode?.let {
				Text(it, color = palette.secondary, style = Type.caption2.bold.copy(fontFamily = FontFamily.Monospace))
			}
			Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(
					departure.originName?.takeIf { isArrivals } ?: departure.destination ?: departure.stopName,
					Modifier.weight(1f, fill = false), style = Type.subheadline, maxLines = 2, overflow = TextOverflow.Ellipsis,
				)
				if (departure.onDemand == "PHONE") Symbol(Symbols.phone, 13.dp, palette.secondary)
				if (departure.onDemand == "DRIVER") Symbol(Symbols.hand, 13.dp, palette.secondary)
				departure.wheelchairAccessible?.takeIf { settings.showWheelchair }?.let {
					Symbol(Symbols.wheelchair, 14.dp, if (it) palette.blue else palette.cancelled)
				}
			}
			if (subtitle.isNotEmpty()) {
				Text(subtitle, color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		departure.platformName?.let { PlatformBadge(it) }
		Column(horizontalAlignment = Alignment.End) {
			Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
				if (departure.isRealtime) RealtimeMark(accent)
				Text(
					departure.time.label(settings.timeFormat, now, imminent = "< 1 min"),
					color = accent, style = Type.subheadline.bold.digits, textDecoration = TextDecoration.LineThrough.takeIf { isSkipped },
				)
			}
			if (note != null) {
				Text(note, color = accent, style = Type.caption2.semibold)
			} else if (aimedTime != null) {
				Text(aimedTime, color = accent.copy(alpha = 0.55f), style = Type.caption2.digits, textDecoration = TextDecoration.LineThrough)
			}
		}
		val isTracked = departure.trackedJourneyId != null
		Symbol(
			if (isTracked) Symbols.locate else Symbols.next, 14.dp, palette.tertiary,
			Modifier.alpha(if (isTracked || departure.hasCalls) 1f else 0f),
		)
	}
}

private fun distanceLabel(meters: Double): String =
	if (meters >= 1000) String.format(Locale.US, "%.1f km", meters / 1000) else "${(meters / 10).roundToInt() * 10} m"

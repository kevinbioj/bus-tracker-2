package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Catalog
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.journeys.PlatformBadge
import fr.kevinbioj.bustracker.journeys.TimeMark
import fr.kevinbioj.bustracker.journeys.scheduledCalls
import fr.kevinbioj.bustracker.support.interfaceLocale
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import java.time.Instant
import kotlin.math.roundToInt

/** [onPlatform] : ce sont ceux d'un seul quai, et non de toute la station. */
fun LazyListScope.departures(
	departures: List<Departure>, catalog: Catalog, now: Instant, isArrivals: Boolean = false, onPlatform: Boolean = false,
	/** Station ou quai du tableau ; sans lui, chaque départ vient de sa propre station. */
	stopRef: String? = null,
) {
	// Sans sa ligne, un passage n'aurait qu'un « ? » pour pictogramme.
	val rows = departures.mapNotNull { departure -> catalog.line(departure.lineId)?.let { departure to it } }
	items(rows) { (departure, line) ->
		val navigate = LocalNavigate.current
		val route = departure.route(stopRef ?: departure.stopAreaRef ?: departure.stopRef)
		val description = if (route is Route.Journey) string(R.string.locates_the_vehicle_on_the_map) else string(R.string.shows_the_stops_served)
		Box(Modifier.tappable(description, onClick = route?.let { { navigate(it) } })) { DepartureRow(departure, line, route, now, isArrivals, onPlatform) }
	}
}

/** Course annoncée au tableau de [stopRef] : sur la carte si on la suit, à défaut sa desserte ; nulle si l'API ne la désigne pas. */
private fun Departure.route(stopRef: String): Route? =
	trackedJourneyId?.let(Route::Journey) ?: scheduledCalls(stopRef)?.let { Route.ScheduledJourney(stopRef, this) }

@Composable
private fun DepartureRow(departure: Departure, line: Line, route: Route?, now: Instant, isArrivals: Boolean, onPlatform: Boolean) {
	val settings = LocalModel.current.settings
	val accent = departure.accent
	val note = departure.note(onPlatform)
	val aimedTime = departure.aimedTime.localTime.takeIf { departure.expectedTime != null && it != departure.expectedTime.localTime }
	val subtitle = listOfNotNull(
		departure.stopAreaName,
		departure.distance?.let(::distanceLabel),
		departure.journeyNumber,
		departure.vehicleNumber?.takeIf { settings.showVehicleNumber }?.let { string(R.string.vehicle_number_short, it) },
		departure.voitureNumber.takeIf { settings.showVoitureNumber },
	).joinToString(" · ")

	Row(
		Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
		Arrangement.spacedBy(12.dp),
		Alignment.CenterVertically,
	) {
		LineBadge(line, 30.dp, 76.dp)
		Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
			departure.missionCode?.let {
				Text(it, color = scheme.onSurfaceVariant, style = Type.labelSmall.bold.copy(fontFamily = FontFamily.Monospace))
			}
			Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(
					departure.originName?.takeIf { isArrivals } ?: departure.headsign,
					Modifier.weight(1f, fill = false), style = Type.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
				)
				departure.onDemand?.let { Symbol(it.symbol, 13.dp, scheme.onSurfaceVariant, description = it.label) }
				departure.wheelchairAccessible?.takeIf { settings.showWheelchair }?.let {
					Symbol(Symbols.wheelchair, 14.dp, if (it) palette.blue else palette.cancelled)
				}
			}
			if (subtitle.isNotEmpty()) {
				Text(subtitle, color = scheme.onSurfaceVariant, style = Type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		departure.platformName?.let { PlatformBadge(it) }
		Column(horizontalAlignment = Alignment.End) {
			TimeMark(
				departure.time.label(settings.timeFormat, now, imminent = "< 1 min"), accent, Type.bodyMedium,
				isRealtime = departure.isRealtime, isStruck = departure.isSkipped,
			)
			if (note != null) {
				Text(note, color = accent, style = Type.labelSmall.semibold)
			} else if (aimedTime != null) {
				Text(aimedTime, color = accent.copy(alpha = 0.55f), style = Type.labelSmall.digits, textDecoration = TextDecoration.LineThrough)
			}
		}
		Symbol(Symbols.locate, 16.dp, scheme.onSurfaceVariant, Modifier.alpha(if (route is Route.Journey) 1f else 0f))
	}
}

private fun distanceLabel(meters: Double): String =
	if (meters >= 1000) String.format(interfaceLocale, "%.1f km", meters / 1000) else "${(meters / 10).roundToInt() * 10} m"

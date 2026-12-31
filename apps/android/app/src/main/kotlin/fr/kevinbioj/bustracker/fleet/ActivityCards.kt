package fr.kevinbioj.bustracker.fleet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.TabRoute
import fr.kevinbioj.bustracker.catalog.Direction
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.support.time
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import java.time.ZoneId

@Composable
fun LineActivityCard(activity: LineActivity, zone: ZoneId) {
	val navigate = LocalNavigate.current
	val line = LocalModel.current.catalog.line(activity.lineId)
	ColoredCard(line, minHeight = 38.dp, isCompact = true, onClick = { navigate(TabRoute.Line(activity.lineId)) }) {
		Box(Modifier.widthIn(min = 44.dp), Alignment.Center) { LineBadge(line, 28.dp, 70.dp) }
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
			val start = activity.startedAt.time(zone)
			if (activity.isOngoing) {
				Text(string(R.string.since), style = Type.bodyLarge)
				Text(start, style = Type.bodyLarge.bold.digits)
			} else {
				Text(start, style = Type.bodyLarge.bold.digits)
				Symbol(Symbols.arrow, 18.dp)
				Text(activity.updatedAt.time(zone), style = Type.bodyLarge.bold.digits)
			}
		}
	}
}

@Composable
fun JourneyActivityCard(journey: JourneyActivity, zone: ZoneId, hasDetails: Boolean) {
	val navigate = LocalNavigate.current
	val line = LocalModel.current.catalog.line(journey.lineId)
	ColoredCard(
		line, minHeight = 54.dp, isCompact = true,
		onClick = { navigate(if (hasDetails) TabRoute.JourneyActivity(journey.id) else TabRoute.Line(journey.lineId)) },
	) {
		Column(Modifier.widthIn(min = 48.dp), Arrangement.spacedBy(1.dp), Alignment.CenterHorizontally) {
			LineBadge(line, 28.dp, 70.dp)
			journey.direction?.let { Text(if (it == Direction.OUTBOUND) string(R.string.direction_outbound) else string(R.string.direction_inbound), style = Type.labelSmall) }
		}
		Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
			for (endpoint in listOf(journey.origin, journey.terminus)) {
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					Text(endpoint.aimedTime.time(zone), style = Type.bodyMedium.bold.digits)
					Text(endpoint.name ?: string(R.string.unknown_stop), style = Type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
			Row(Modifier.alpha(0.85f), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
				Symbol(Symbols.eye, 14.dp)
				val start = journey.startedAt.time(zone)
				val seen = if (journey.ongoing) string(R.string.seen_since, start) else string(R.string.seen_from_to, start, journey.updatedAt.time(zone))
				Text(seen + journey.voitureNumber?.let { " " + string(R.string.voiture_suffix, it) }.orEmpty(), style = Type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
	}
}

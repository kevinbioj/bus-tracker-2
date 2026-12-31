package fr.kevinbioj.bustracker.fleet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.zoneOrDefault
import fr.kevinbioj.bustracker.journeys.CallStatus
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.support.time
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.rememberPolled
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.semibold

private val TimeWidth = 52.dp
private val ColumnSpacing = 8.dp

@Composable
fun JourneyActivityView(id: Int) {
	val catalog = LocalModel.current.catalog
	val journey = rememberPolled(id) {
		API.fetch(FleetEndpoints.journeyActivity(id))?.also { loaded -> catalog.loadLine(loaded.lineId)?.networkId?.let { catalog.loadNetwork(it) } }
	}.value
	val line = catalog.line(journey?.lineId)
	val zone = catalog.network(line?.networkId).zoneOrDefault

	Screen(
		title = journey?.terminus?.name ?: string(R.string.trip),
		subtitle = line?.label,
		overlay = if (journey == null) ({ Loading() }) else null,
	) {
		if (journey == null) return@Screen
		stickyHeader {
			Row(Modifier.fillMaxWidth().background(scheme.surface).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(ColumnSpacing)) {
				Text(string(R.string.stop), Modifier.weight(1f), scheme.onSurfaceVariant, style = Type.bodyMedium.semibold)
				Text(string(R.string.time_scheduled), color = scheme.onSurfaceVariant, style = Type.bodyMedium.semibold)
				Text(string(R.string.time_actual), Modifier.width(TimeWidth), scheme.onSurfaceVariant, style = Type.bodyMedium.semibold, textAlign = TextAlign.End)
			}
		}
		items(journey.calls, { it.order }) { call ->
			val isSkipped = call.callStatus == CallStatus.SKIPPED
			ListRow(minHeight = 44.dp, spacing = ColumnSpacing) {
				Text(
					call.stopName, Modifier.weight(1f), style = Type.bodyMedium,
					textDecoration = TextDecoration.LineThrough.takeIf { isSkipped },
				)
				Text(call.aimedTime.time(zone), color = scheme.onSurfaceVariant, style = Type.bodyMedium.digits)
				Text(
					if (isSkipped) string(R.string.cancelled_short) else call.realTime.time(zone), Modifier.width(TimeWidth),
					if (isSkipped) palette.cancelled else if (call.realTime == null) scheme.onSurfaceVariant else palette.onTime,
					style = Type.bodyMedium.bold.digits, textAlign = TextAlign.End,
				)
			}
		}
	}
}

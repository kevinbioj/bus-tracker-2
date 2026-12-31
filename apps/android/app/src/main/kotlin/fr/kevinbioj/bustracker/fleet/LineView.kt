package fr.kevinbioj.bustracker.fleet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.TabRoute
import fr.kevinbioj.bustracker.catalog.CatalogEndpoints
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.zoneOrDefault
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.naturalOrder
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.support.time
import fr.kevinbioj.bustracker.ui.ActionButton
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.rememberPolled
import fr.kevinbioj.bustracker.ui.scheme
import java.time.LocalDate

@Composable
fun LineView(id: Int) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	// Pas le référentiel : seule cette réponse donne les mois et la date de service.
	val line = rememberPolled(id) { API.fetch(CatalogEndpoints.line(id)) }.value
	var chosenDate by remember { mutableStateOf<String?>(null) }
	val firstDate = remember(line?.id) { line?.let { it.latestServiceDate ?: LocalDate.now().toString() } }
	val date = chosenDate ?: firstDate
	val assignments = rememberPolled(id, date) { date?.let { loadAssignments(id, it) } }.value
	val network = model.catalog.network(line?.networkId)
	val zone = network.zoneOrDefault

	ActiveEffect(line?.networkId) { line?.networkId?.let { model.catalog.loadNetwork(it) } }

	Screen(
		title = line?.label.orEmpty(),
		overlay = if (line == null) ({ Loading() }) else null,
	) {
		if (line == null) return@Screen
		item(key = "card") {
			ColoredCard(line, spacing = 14.dp) {
				LineBadge(line, 44.dp, 110.dp)
				Column {
					Text(line.label, style = Type.titleLarge.bold)
					Text(network?.name.orEmpty(), style = Type.bodyMedium)
				}
			}
		}
		if (line.isActive) {
			item(key = "map") {
				Box(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
					ActionButton(string(R.string.view_on_the_map), Symbols.mapOutline, Modifier.fillMaxWidth()) { model.showOnMap(line) }
				}
			}
		}
		stickyHeader(key = "days") {
			DayStrip(line.activeMonths, assignments?.activeDays.orEmpty(), date) { chosenDate = it }
		}
		if (assignments == null) return@Screen
		if (assignments.vehicles.isEmpty()) message(string(R.string.no_vehicle_was_seen_on_this_line_on))
		items(assignments.vehicles, { it.id }) { assignment ->
			ListRow({ navigate(TabRoute.Vehicle(assignment.id)) }, minHeight = 64.dp) {
				Text(assignment.number, Modifier.widthIn(min = 58.dp), style = Type.titleMedium.digits)
				Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
					assignment.designation?.let { Text(it, style = Type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
					val ranges = assignment.activities.joinToString(", ") { range ->
						val start = range.startedAt.time(zone)
						range.endedAt?.let { "$start → ${it.time(zone)}" } ?: string(R.string.since_time, start)
					}
					Text(ranges, color = scheme.onSurfaceVariant, style = Type.bodySmall.digits)
				}
			}
		}
	}
}

private suspend fun loadAssignments(lineId: Int, date: String): LineAssignments? =
	API.fetch(FleetEndpoints.lineAssignments(lineId, date))?.let { loaded ->
		loaded.copy(vehicles = loaded.vehicles.sortedWith(compareBy(naturalOrder) { it.number }))
	}

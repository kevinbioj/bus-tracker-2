package fr.kevinbioj.bustracker.filter

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.alerts.AlertsButton
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.catalog.zoneOrDefault
import fr.kevinbioj.bustracker.fleet.FleetEndpoints
import fr.kevinbioj.bustracker.fleet.Vehicle
import fr.kevinbioj.bustracker.journeys.PositionKind
import fr.kevinbioj.bustracker.journeys.query
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.Timestamp
import fr.kevinbioj.bustracker.support.time
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.Branding
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.SwipeAction
import fr.kevinbioj.bustracker.ui.SwipeRow
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.plainRows
import fr.kevinbioj.bustracker.ui.poll
import fr.kevinbioj.bustracker.ui.rememberPolled
import fr.kevinbioj.bustracker.ui.semibold
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** Ce qui circule sous le filtre actif : véhicules d'une ou plusieurs lignes, ou lignes d'un réseau. */
@Composable
fun LiveLinesView() {
	val model = LocalModel.current
	val filter = model.filter ?: return
	key(filter) { if (filter.isByLine) LiveVehicles(filter) else RunningLines(filter) }
}

@Composable
private fun ChangeFilterButton() {
	val navigator = LocalModel.current.navigator
	BarButton("Changer de ligne", Symbols.filter) {
		navigator.closeSheet()
		navigator.isPickingFilter = true
	}
}

@Composable
private fun RunningLines(filter: MapFilter) {
	val model = LocalModel.current
	val network = model.catalog.network(filter.networkId)
	// Le nombre de véhicules de chaque ligne arrive avec son réseau.
	ActiveEffect(filter.networkId) { poll(20) { model.catalog.loadNetwork(filter.networkId, force = true) } }
	Screen("Lignes en service", network?.name, leading = { ChangeFilterButton() }) {
		val running = network?.lines.orEmpty().filter { it.onlineMarkerCount > 0 }.sortedWith(Line.order)
		plainRows(running, { it.id }) { line ->
			ListRow(onClick = { model.filterBy(line) }, horizontalPadding = 16.dp) {
				Box(Modifier.widthIn(min = 56.dp)) { LineBadge(line, 30.dp) }
				Text(line.label, Modifier.weight(1f), style = Type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text("${line.onlineMarkerCount}", color = palette.secondary, style = Type.subheadline.digits)
			}
		}
	}
}

/** [id] est celui de la course, à retrouver sur la carte. */
private data class LiveEntry(val id: String, val title: String, val subtitle: String, val line: Line, val vehicleId: Int?)

@Composable
private fun LiveVehicles(filter: MapFilter) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val lines = model.filteredLines
	val network = model.catalog.network(filter.networkId)
	val entries = rememberPolled(lines.map { it.id }, seconds = 10) {
		if (lines.isEmpty()) null
		else lines.flatMap { loadEntries(it, network.zoneOrDefault, model.settings.positionKinds) }.distinctBy { it.id }
	}.value

	Screen(
		title = "Véhicules en ligne",
		subtitle = lines.singleOrNull()?.label ?: network?.name,
		leading = { ChangeFilterButton() },
	) {
		val alerts = lines.flatMap { model.live.lineAlerts[it.id].orEmpty() }.distinctBy { it.id }
		if (alerts.isNotEmpty()) {
			item { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { AlertsButton("Perturbations sur la ligne", alerts) } }
		}
		if (entries == null) {
			item { Loading() }
			return@Screen
		}
		if (entries.isEmpty()) message("Aucun véhicule identifiable ne circule sur la ligne.")
		plainRows(entries, { it.id }) { entry ->
			val history = entry.vehicleId?.let { id -> SwipeAction("Historique", Symbols.history, Branding) { navigate(Route.Vehicle(id)) } }
			SwipeRow(trailing = history) {
				ListRow(onClick = { navigate(Route.Journey(entry.id)) }, horizontalPadding = 16.dp) {
					if (lines.size > 1) LineBadge(entry.line, 28.dp, 60.dp)
					Column(Modifier.weight(1f)) {
						Text(entry.title, style = Type.subheadline.semibold)
						Text(entry.subtitle, color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
					}
					Symbol(Symbols.locate, 15.dp, palette.tertiary)
				}
			}
		}
	}
}

@Serializable
private data class OnlineJourney(
	val id: String,
	val number: String? = null,
	val monitoredStop: String? = null,
	val destination: String? = null,
	val departureTime: Timestamp? = null,
)

/** Les trains se suivent par leur course, le reste par son véhicule. */
private suspend fun loadEntries(line: Line, zone: ZoneId, kinds: Set<PositionKind>): List<LiveEntry> =
	if (line.type == VehicleType.RAIL) trains(line, zone, kinds) else vehicles(line, zone)

private suspend fun trains(line: Line, zone: ZoneId, kinds: Set<PositionKind>): List<LiveEntry> =
	API.fetch(Endpoint.of<List<OnlineJourney>>("lines", line.id, "online-journeys", query = kinds.query())).orEmpty().map { train ->
		val next = train.monitoredStop?.let { " · $it à ${train.departureTime.time(zone)}" }.orEmpty()
		LiveEntry(train.id, train.number ?: "Train", "→ ${train.destination ?: "—"}$next", line, vehicleId = null)
	}

private suspend fun vehicles(line: Line, zone: ZoneId): List<LiveEntry> =
	API.fetch(FleetEndpoints.onlineVehicles(line.id)).orEmpty()
		.filter { it.isOnline }.sortedWith(Vehicle.order).mapNotNull { vehicle ->
			val markerId = vehicle.activity.markerId ?: return@mapNotNull null
			val since = "depuis ${vehicle.activity.since.time(zone)}"
			LiveEntry(markerId, "n°${vehicle.number}", listOfNotNull(vehicle.designation, since).joinToString(" · "), line, vehicle.id)
		}

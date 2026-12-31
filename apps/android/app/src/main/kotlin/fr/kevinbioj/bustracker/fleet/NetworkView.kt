package fr.kevinbioj.bustracker.fleet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.SheetRoute
import fr.kevinbioj.bustracker.app.TabRoute
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.catalog.NotesButton
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.catalog.rememberNotes
import fr.kevinbioj.bustracker.catalog.zoneOrDefault
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.day
import fr.kevinbioj.bustracker.support.format
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.support.plural
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.support.time
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.BarMenu
import fr.kevinbioj.bustracker.ui.Branding
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.MenuDivider
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.MenuTitle
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Search
import fr.kevinbioj.bustracker.ui.Segmented
import fr.kevinbioj.bustracker.ui.SwipeAction
import fr.kevinbioj.bustracker.ui.SwipeRow
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.rememberPolled
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

private enum class Section { VEHICLES, LINES }

private enum class Sort { NUMBER, ACTIVITY }

@Composable
fun NetworkView(id: Int) {
	val model = LocalModel.current
	val network = model.catalog.network(id)
	val hasVehicles = network?.hasVehiclesFeature == true
	var section by remember { mutableStateOf(Section.VEHICLES) }
	val current = if (hasVehicles) section else Section.LINES
	val polledVehicles = rememberPolled(id, hasVehicles) { if (hasVehicles) API.fetch(FleetEndpoints.vehiclesOfNetwork(id)) else null }
	val vehicles = polledVehicles.value
	var query by remember { mutableStateOf("") }
	var sort by remember { mutableStateOf(Sort.NUMBER) }
	var type by remember { mutableStateOf<VehicleType?>(null) }
	var operatorId by remember { mutableStateOf<Int?>(null) }
	var showsArchived by remember { mutableStateOf(false) }

	// Les véhicules en ligne par ligne, livrés avec le réseau, doivent être ceux de l'instant.
	ActiveEffect(id) { model.catalog.refreshNetwork(id) }

	Screen(
		title = network?.name.orEmpty(),
		subtitle = network?.authority,
		emblem = { NetworkLogo(network, Modifier.size(56.dp, 36.dp)) },
		actions = {
			BarMenu(string(R.string.options), Symbols.filter) {
				if (current == Section.VEHICLES) {
					MenuItem(string(R.string.sort_by_number), Symbols.number, sort == Sort.NUMBER) { sort = Sort.NUMBER }
					MenuItem(string(R.string.sort_by_activity), Symbols.clock, sort == Sort.ACTIVITY) { sort = Sort.ACTIVITY }
					val types = vehicles.orEmpty().map { it.type }.distinct().sorted()
					Choices(string(R.string.type), string(R.string.all_types), types.map { it to it.label }, type) { type = it }
					Choices(string(R.string.operator_filter), string(R.string.all_operators), network?.operators.orEmpty().map { it.id to it.name }, operatorId) { operatorId = it }
					MenuDivider()
				}
				MenuItem(if (current == Section.VEHICLES) string(R.string.archived_vehicles) else string(R.string.archived_lines), Symbols.archive, showsArchived) {
					showsArchived = !showsArchived
				}
			}
			BarButton(string(R.string.view_on_the_map), Symbols.mapOutline) { model.showNetworkOnMap(id) }
		},
		search = Search(query, if (current == Section.VEHICLES) string(R.string.number_or_designation) else string(R.string.search_for_a_line)) { query = it },
		header = {
			Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
				if (hasVehicles) Segmented(listOf(Section.VEHICLES to string(R.string.vehicles), Section.LINES to string(R.string.lines)), current) { section = it }
				Row(Modifier.defaultMinSize(minHeight = 28.dp), verticalAlignment = Alignment.CenterVertically) {
					if (current == Section.VEHICLES) FleetCount(vehicles.orEmpty())
					Spacer(Modifier.weight(1f))
					NotesButton(rememberNotes(listOf(id)))
				}
			}
		},
		onRefresh = {
			model.catalog.loadNetwork(id, force = true)
			polledVehicles.refresh()
		},
	) {
		if (current == Section.VEHICLES) {
			if (vehicles == null) {
				item { Loading() }
				return@Screen
			}
			val displayed = vehicles.filter {
				it.isArchived == showsArchived && (type == null || it.type == type) && (operatorId == null || it.operatorId == operatorId) &&
					"${it.number} ${it.designation.orEmpty()}".matches(query)
			}.sortedWith(if (sort == Sort.NUMBER) Vehicle.order else Vehicle.activityOrder)
			if (displayed.isEmpty()) message(string(R.string.no_vehicle_matches_these_criteria))
			items(displayed, { it.id }) { VehicleRow(it, network.zoneOrDefault) }
		} else {
			val lines = network?.lines
			if (lines == null) {
				item { Loading() }
				return@Screen
			}
			val displayed = lines.filter { it.isActive != showsArchived && it.number.matches(query) }
				.sortedWith(if (showsArchived) Line.archiveOrder(network.zoneOrDefault) else Line.order)
			if (displayed.isEmpty()) message(string(R.string.no_line_matches_this_search))
			items(displayed, { it.id }) { LineRow(it) }
		}
	}
}

@Composable
private fun <T> Choices(title: String, none: String, options: List<Pair<T, String>>, selection: T?, onSelect: (T?) -> Unit) {
	if (options.size < 2) return
	MenuDivider()
	MenuTitle(title)
	MenuItem(none, isChecked = selection == null) { onSelect(null) }
	for ((value, label) in options) MenuItem(label, isChecked = value == selection) { onSelect(value) }
}

@Composable
private fun FleetCount(vehicles: List<Vehicle>) {
	val active = vehicles.filterNot { it.isArchived }
	Text(plural(R.plurals.vehicles_in_service, active.size, active.count { it.isOnline }, active.size), color = scheme.onSurfaceVariant, style = Type.bodyMedium)
}

@Composable
private fun VehicleRow(vehicle: Vehicle, zone: ZoneId) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val line = if (vehicle.isOnline) model.catalog.line(vehicle.activity.lineId) else null
	val locate = vehicle.activity.markerId?.let { id ->
		SwipeAction(string(R.string.locate), Symbols.locationFilled, Branding) { model.showOnMap(SheetRoute.Journey(id)) }
	}
	SwipeRow(trailing = locate) {
		ColoredCard(line, spacing = 10.dp, onClick = { navigate(TabRoute.Vehicle(vehicle.id)) }) {
			Symbol(vehicle.type.symbol, 24.dp)
			Text(vehicle.number, Modifier.widthIn(min = 58.dp), style = Type.titleLarge.bold.digits, maxLines = 1)
			Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
				vehicle.designation?.let { Text(it, style = Type.bodyMedium.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
				Text(status(vehicle, zone), style = Type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
			if (line != null) LineBadge(line, 32.dp, 64.dp)
			else Symbol(if (vehicle.isArchived) Symbols.archive else Symbols.asleep, 20.dp, scheme.onSurfaceVariant)
		}
	}
}

private fun status(vehicle: Vehicle, zone: ZoneId): String {
	vehicle.archivedLabel(zone)?.let { return it }
	val since = vehicle.activity.since?.instant ?: return if (vehicle.isOnline) string(R.string.in_service) else string(R.string.offline)
	if (vehicle.isOnline) return string(R.string.in_service_since, since.time(zone))
	val isOld = Duration.between(since, Instant.now()).toDays() > 365
	if (isOld) return string(R.string.offline_since_date, since.day(zone))
	return string(R.string.offline_since_date_time, since.format(string(R.string.day_month_pattern), zone), since.time(zone))
}

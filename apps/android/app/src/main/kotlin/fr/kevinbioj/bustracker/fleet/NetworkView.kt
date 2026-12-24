package fr.kevinbioj.bustracker.fleet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.catalog.RichText
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.catalog.zoneOrDefault
import fr.kevinbioj.bustracker.filter.MapFilter
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.day
import fr.kevinbioj.bustracker.support.format
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.BarMenu
import fr.kevinbioj.bustracker.ui.Branding
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.MenuDivider
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.MenuTitle
import fr.kevinbioj.bustracker.ui.ModalSheet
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
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.rememberPolled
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
	var notes by remember { mutableStateOf(emptyList<NetworkNote>()) }
	var showsNotes by remember { mutableStateOf(false) }
	var query by remember { mutableStateOf("") }
	var sort by remember { mutableStateOf(Sort.NUMBER) }
	var type by remember { mutableStateOf<VehicleType?>(null) }
	var operatorId by remember { mutableStateOf<Int?>(null) }
	var showsArchived by remember { mutableStateOf(false) }

	// Les véhicules en ligne par ligne, livrés avec le réseau, doivent être ceux de l'instant.
	ActiveEffect(id) { model.catalog.loadNetwork(id, force = true) }
	ActiveEffect(id) { API.fetch(FleetEndpoints.notes(id))?.let { notes = it } }

	Screen(
		title = network?.name.orEmpty(),
		trailing = {
			if (notes.isNotEmpty()) BarButton("Notes", Symbols.info) { showsNotes = true }
			BarMenu("Options", Symbols.filter) {
				if (current == Section.VEHICLES) {
					MenuItem("Trier par numéro", Symbols.number, sort == Sort.NUMBER) { sort = Sort.NUMBER }
					MenuItem("Trier par activité", Symbols.clock, sort == Sort.ACTIVITY) { sort = Sort.ACTIVITY }
					val types = vehicles.orEmpty().map { it.type }.distinct().sorted()
					Choices("Type", "Tous les types", types.map { it to it.label }, type) { type = it }
					Choices("Opérateur", "Tous les opérateurs", network?.operators.orEmpty().map { it.id to it.name }, operatorId) { operatorId = it }
					MenuDivider()
				}
				MenuItem(if (current == Section.VEHICLES) "Véhicules archivés" else "Lignes archivées", Symbols.archive, showsArchived) {
					showsArchived = !showsArchived
				}
			}
			BarButton("Voir sur la carte", Symbols.mapOutline) { model.showOnMap(MapFilter(id)) }
		},
		search = Search(query, if (current == Section.VEHICLES) "Numéro ou désignation" else "Rechercher une ligne") { query = it },
		header = {
			NetworkHeader(network, vehicles.takeIf { current == Section.VEHICLES }) {
				if (hasVehicles) Segmented(listOf(Section.VEHICLES to "Véhicules", Section.LINES to "Lignes"), current) { section = it }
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
			if (displayed.isEmpty()) message("Aucun véhicule ne correspond à ces critères.")
			items(displayed, { it.id }) { VehicleRow(it, network.zoneOrDefault) }
		} else {
			val lines = network?.lines
			if (lines == null) {
				item { Loading() }
				return@Screen
			}
			val displayed = lines.filter { it.isActive != showsArchived && it.number.matches(query) }
				.sortedWith(if (showsArchived) Line.archiveOrder(network.zoneOrDefault) else Line.order)
			if (displayed.isEmpty()) message("Aucune ligne ne correspond à cette recherche.")
			items(displayed, { it.id }) { LineRow(it) }
		}
	}
	if (showsNotes) ModalSheet({ showsNotes = false }) { NotesView(notes) }
}

/** Partie de menu qui restreint à l'une des [options], ou à aucune ; absente s'il n'y a pas à choisir. */
@Composable
private fun <T> Choices(title: String, none: String, options: List<Pair<T, String>>, selection: T?, onSelect: (T?) -> Unit) {
	if (options.size < 2) return
	MenuDivider()
	MenuTitle(title)
	MenuItem(none, isChecked = selection == null) { onSelect(null) }
	for ((value, label) in options) MenuItem(label, isChecked = value == selection) { onSelect(value) }
}

@Composable
private fun NetworkHeader(network: Network?, vehicles: List<Vehicle>?, picker: @Composable () -> Unit) {
	Column(Modifier.padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp)) {
		Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
			NetworkLogo(network, Modifier.size(76.dp, 48.dp))
			Column {
				Text(network?.name.orEmpty(), style = Type.title2, maxLines = 1, overflow = TextOverflow.Ellipsis)
				network?.authority?.let { Text(it, color = palette.secondary, style = Type.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis) }
			}
		}
		picker()
		if (vehicles != null) {
			val active = vehicles.filterNot { it.isArchived }
			Text("${active.count { it.isOnline }}/${active.size} véhicules en circulation", color = palette.secondary, style = Type.footnote)
		}
	}
}

@Composable
private fun NotesView(notes: List<NetworkNote>) {
	Screen("Notes du réseau") {
		section(items = notes, key = { it.id }) { note ->
			Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(6.dp)) {
				Text(note.title, style = Type.headline)
				note.content?.let { content -> RichText(content, Type.callout) }
			}
		}
	}
}

@Composable
private fun VehicleRow(vehicle: Vehicle, zone: ZoneId) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val line = if (vehicle.isOnline) model.catalog.line(vehicle.activity.lineId) else null
	val locate = vehicle.activity.markerId?.let { id ->
		SwipeAction("Localiser", Symbols.locationFilled, Branding) { model.showOnMap(Route.Journey(id)) }
	}
	SwipeRow(trailing = locate) {
		ColoredCard(line, spacing = 10.dp, onClick = { navigate(Route.Vehicle(vehicle.id)) }) {
			Symbol(vehicle.type.symbol, 24.dp)
			Text(vehicle.number, Modifier.widthIn(min = 58.dp), style = Type.title3.bold.digits, maxLines = 1)
			Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
				vehicle.designation?.let { Text(it, style = Type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
				Text(status(vehicle, zone), style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
			if (line != null) LineBadge(line, 32.dp, 64.dp)
			else Symbol(if (vehicle.isArchived) Symbols.archive else Symbols.asleep, 20.dp, palette.secondary)
		}
	}
}

private fun status(vehicle: Vehicle, zone: ZoneId): String {
	vehicle.archivedLabel(zone)?.let { return it }
	val since = vehicle.activity.since?.instant ?: return if (vehicle.isOnline) "En circulation" else "Hors-ligne"
	if (vehicle.isOnline) return "En circulation depuis ${since.format("HH:mm", zone)}"
	val isOld = Duration.between(since, Instant.now()).toDays() > 365
	return "Hors-ligne depuis le ${if (isOld) since.day(zone) else since.format("dd/MM 'à' HH:mm", zone)}"
}

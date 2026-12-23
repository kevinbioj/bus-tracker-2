package fr.kevinbioj.bustracker.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.MapFilter
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.data.API
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.Network
import fr.kevinbioj.bustracker.data.NetworkNote
import fr.kevinbioj.bustracker.data.Region
import fr.kevinbioj.bustracker.data.Vehicle
import fr.kevinbioj.bustracker.data.VehicleType
import fr.kevinbioj.bustracker.data.zoneOrDefault
import fr.kevinbioj.bustracker.support.APIDate
import fr.kevinbioj.bustracker.support.counted
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.support.naturalOrder
import fr.kevinbioj.bustracker.support.plainText
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.BarMenu
import fr.kevinbioj.bustracker.ui.Branding
import fr.kevinbioj.bustracker.ui.ListRow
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
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch

@Composable
fun NetworksView() {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val scope = rememberCoroutineScope()
	val settings = model.settings
	val networks = model.displayedNetworks
	val byRegion = networks.groupBy { it.regionId }

	Screen(
		title = "Données",
		isLarge = true,
		isGrouped = true,
		trailing = {
			BarMenu("Réseaux à afficher", Symbols.filter) { close ->
				for ((value, label) in listOf(true to "Réseaux avec historique", false to "Tous les réseaux")) {
					MenuItem(label, isChecked = settings.onlyNetworksWithHistory == value) {
						close()
						settings.onlyNetworksWithHistory = value
					}
				}
			}
		},
		onRefresh = model.catalog::load,
		overlay = when {
			model.catalog.failed -> ({
				Unavailable("Données indisponibles", Symbols.offline) {
					Box(
						Modifier.clip(CircleShape).background(Branding).tappable { scope.launch { model.catalog.load() } }
							.padding(horizontal = 20.dp, vertical = 11.dp),
					) { Text("Réessayer", color = Color.White, style = Type.headline) }
				}
			})
			model.catalog.networks.isEmpty() -> ({ Loading() })
			else -> null
		},
	) {
		networks("Réseaux favoris", networks.filter { it.id in settings.favoriteNetworks }, key = "favorite")
		section(
			"Régions",
			if (settings.onlyNetworksWithHistory) "Seuls les réseaux avec historique des véhicules sont affichés."
			else "Les réseaux sans historique des véhicules apparaissent en grisé.",
			model.catalog.regions.filter { it.id in byRegion }, key = { "region-${it.id}" },
		) { region -> RegionRow(region, byRegion[region.id].orEmpty()) { navigate(Route.Region(region.id)) } }
		networks("Autres réseaux", byRegion[null].orEmpty())
	}
}

@Composable
private fun RegionRow(region: Region, networks: List<Network>, onClick: () -> Unit) {
	ListRow(onClick, hasChevron = true, minHeight = 65.dp, spacing = 6.dp) {
		Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
			// Android ne coupe pas aux traits d'union sans qu'on l'y invite.
			Text(region.name.replace("-", "-\u200B"), style = Type.body.semibold)
			Text(counted(networks.size, "réseau", "réseaux"), color = palette.secondary, style = Type.caption)
		}
		for (network in networks.filter { it.logoHref != null }.distinctBy { it.logoHref }.take(3)) NetworkLogo(network, Modifier.size(38.dp, 26.dp))
	}
}

@Composable
fun RegionView(id: Int) {
	val model = LocalModel.current
	Screen(model.catalog.regions.firstOrNull { it.id == id }?.name.orEmpty(), isLarge = true, isGrouped = true) {
		networks(null, model.displayedNetworks.filter { it.regionId == id })
	}
}

private enum class Section { VEHICLES, LINES }

private enum class Sort { NUMBER, ACTIVITY }

@Composable
fun NetworkView(id: Int) {
	val model = LocalModel.current
	val network = model.catalog.network(id)
	val hasVehicles = network?.hasVehiclesFeature == true
	var section by remember { mutableStateOf(Section.VEHICLES) }
	val current = if (hasVehicles) section else Section.LINES
	var vehicles by remember { mutableStateOf<List<Vehicle>?>(null) }
	var notes by remember { mutableStateOf(emptyList<NetworkNote>()) }
	var showsNotes by remember { mutableStateOf(false) }
	var query by remember { mutableStateOf("") }
	var sort by remember { mutableStateOf(Sort.NUMBER) }
	var type by remember { mutableStateOf<VehicleType?>(null) }
	var operatorId by remember { mutableStateOf<Int?>(null) }
	var showsArchived by remember { mutableStateOf(false) }

	suspend fun reload(force: Boolean) {
		if (force) model.catalog.loadNetwork(id, force = true)
		if (model.catalog.network(id)?.hasVehiclesFeature != true) return
		API.tryGet<List<Vehicle>>("vehicles", query = listOf("networkId" to "$id"))?.let { vehicles = it }
	}
	ActiveEffect(id) {
		model.catalog.loadNetwork(id)
		API.tryGet<List<NetworkNote>>("networks", "$id", "notes")?.let { notes = it }
		poll(20) { reload(force = false) }
	}

	Screen(
		title = network?.name.orEmpty(),
		trailing = {
			if (notes.isNotEmpty()) BarButton("Notes", Symbols.info) { showsNotes = true }
			BarMenu("Options", Symbols.filter) { close ->
				if (current == Section.VEHICLES) {
					MenuItem("Trier par numéro", Symbols.number, sort == Sort.NUMBER) { sort = Sort.NUMBER; close() }
					MenuItem("Trier par activité", Symbols.clock, sort == Sort.ACTIVITY) { sort = Sort.ACTIVITY; close() }
					val types = vehicles.orEmpty().map { it.type }.distinct().sorted()
					if (types.size > 1) {
						MenuDivider()
						MenuTitle("Type")
						MenuItem("Tous les types", isChecked = type == null) { type = null; close() }
						for (value in types) MenuItem(value.label, isChecked = type == value) { type = value; close() }
					}
					val operators = network?.operators.orEmpty()
					if (operators.size > 1) {
						MenuDivider()
						MenuTitle("Opérateur")
						MenuItem("Tous les opérateurs", isChecked = operatorId == null) { operatorId = null; close() }
						for (value in operators) MenuItem(value.name, isChecked = operatorId == value.id) { operatorId = value.id; close() }
					}
					MenuDivider()
				}
				MenuItem(if (current == Section.VEHICLES) "Véhicules archivés" else "Lignes archivées", Symbols.archive, showsArchived) {
					showsArchived = !showsArchived
					close()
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
		onRefresh = { reload(force = true) },
	) {
		if (current == Section.VEHICLES) {
			val loaded = vehicles
			if (loaded == null) {
				item { Loading() }
				return@Screen
			}
			val order = compareBy(naturalOrder) { vehicle: Vehicle -> vehicle.number }
			val displayed = loaded.filter {
				(it.archivedAt != null) == showsArchived && (type == null || it.type == type) && (operatorId == null || it.operatorId == operatorId) &&
					(query.isEmpty() || "${it.number} ${it.designation.orEmpty()}".matches(query))
			}.sortedWith(
				if (sort == Sort.NUMBER) order
				else compareByDescending<Vehicle> { it.isOnline }.thenByDescending { it.activity.since.orEmpty() }.then(order),
			)
			if (displayed.isEmpty()) message("Aucun véhicule ne correspond à ces critères.")
			items(displayed.size, { displayed[it].id }) { VehicleRow(displayed[it], network.zoneOrDefault) }
		} else {
			val lines = network?.lines
			if (lines == null) {
				item { Loading() }
				return@Screen
			}
			val displayed = lines.filter { it.isActive != showsArchived && (query.isEmpty() || it.number.matches(query)) }
				.sortedWith(if (showsArchived) Line.archiveOrder(network.zoneOrDefault) else Line.order)
			if (displayed.isEmpty()) message("Aucune ligne ne correspond à cette recherche.")
			items(displayed.size, { displayed[it].id }) { LineRow(displayed[it]) }
		}
	}
	if (showsNotes) ModalSheet({ showsNotes = false }) { NotesView(notes) }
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
			val active = vehicles.filter { it.archivedAt == null }
			Text("${active.count { it.isOnline }}/${active.size} véhicules en circulation", color = palette.secondary, style = Type.footnote)
		}
	}
}

@Composable
private fun NotesView(notes: List<NetworkNote>) {
	val catalog = LocalModel.current.catalog
	Screen("Notes du réseau") {
		section(items = notes, key = { it.id }) { note ->
			Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(6.dp)) {
				Text(note.title, style = Type.headline)
				note.content?.let { content -> Text(content.plainText { catalog.line(it)?.number }, style = Type.callout) }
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
		SwipeAction("Localiser", Symbols.location, Branding) { model.showOnMap(Route.Journey(id)) }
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
			else Symbol(if (vehicle.archivedAt == null) Symbols.asleep else Symbols.archive, 20.dp, palette.secondary)
		}
	}
}

private fun status(vehicle: Vehicle, zone: ZoneId): String {
	vehicle.archivedAt?.let(APIDate::parse)?.let { return "Archivé le ${APIDate.format(it, "dd/MM/yyyy", zone)}" }
	val since = vehicle.activity.since?.let(APIDate::parse) ?: return if (vehicle.isOnline) "En circulation" else "Hors-ligne"
	if (vehicle.isOnline) return "En circulation depuis ${APIDate.format(since, "HH:mm", zone)}"
	val isOld = Duration.between(since, Instant.now()).toDays() > 365
	return "Hors-ligne depuis le ${APIDate.format(since, if (isOld) "dd/MM/yyyy" else "dd/MM 'à' HH:mm", zone)}"
}

package fr.kevinbioj.bustracker.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.app.MapFilter
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.app.filter
import fr.kevinbioj.bustracker.app.positionQuery
import fr.kevinbioj.bustracker.data.API
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.Network
import fr.kevinbioj.bustracker.data.OnlineJourney
import fr.kevinbioj.bustracker.data.Vehicle
import fr.kevinbioj.bustracker.data.VehicleType
import fr.kevinbioj.bustracker.data.zoneOrDefault
import fr.kevinbioj.bustracker.support.APIDate
import fr.kevinbioj.bustracker.support.counted
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.support.naturalOrder
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.Branding
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.LocalDismiss
import fr.kevinbioj.bustracker.ui.PlainSeparator
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Search
import fr.kevinbioj.bustracker.ui.StackHost
import fr.kevinbioj.bustracker.ui.SwipeAction
import fr.kevinbioj.bustracker.ui.SwipeRow
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.insetAfter
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable

/** Choix d'un réseau, puis éventuellement de lignes. */
@Composable
fun FilterPicker() {
	val model = LocalModel.current
	// La racine, sans réseau choisi, puis le réseau.
	var path by remember { mutableStateOf(listOf(null) + listOfNotNull(model.filter?.networkId)) }
	StackHost(path, onBack = { path = listOf(null) }) { networkId ->
		if (networkId == null) NetworkPicker { path = listOf(null, it.id) }
		// Un choix à valider : on en sort par son bouton ou en revenant aux réseaux.
		else CompositionLocalProvider(LocalDismiss provides null) { LinePicker(networkId) }
	}
}

private val LogoWidth = 52.dp
private val BadgeWidth = 52.dp

@Composable
private fun NetworkPicker(onSelect: (Network) -> Unit) {
	val model = LocalModel.current
	var query by remember { mutableStateOf("") }
	val networks = model.networksInCountries
	Screen(
		title = "Filtrer la carte",
		search = Search(query, "Rechercher un réseau ou une ville") { query = it },
	) {
		val row = @Composable { network: Network ->
			ListRow(onClick = { onSelect(network) }, hasChevron = true, minHeight = 60.dp) {
				NetworkLogo(network, Modifier.size(LogoWidth, 32.dp))
				NetworkNames(network, Modifier.weight(1f))
			}
		}
		if (query.isEmpty()) {
			section("Réseaux favoris", items = networks.filter { it.id in model.settings.favoriteNetworks }, key = { "favorite-${it.id}" }, separatorInset = insetAfter(LogoWidth), row = row)
		}
		section(
			if (query.isEmpty()) "Tous les réseaux" else "Résultats",
			items = networks.filter { it.matches(query) }, key = { it.id }, separatorInset = insetAfter(LogoWidth), row = row,
		)
	}
}

@Composable
private fun LinePicker(networkId: Int) {
	val model = LocalModel.current
	val network = model.catalog.network(networkId)
	var query by remember { mutableStateOf("") }
	var selection by remember {
		mutableStateOf(model.filter?.takeIf { it.networkId == networkId }?.lineIds.orEmpty().toSet())
	}
	LaunchedEffect(networkId) { model.catalog.loadNetwork(networkId, force = true) }

	val lines = remember(network, query) {
		network?.lines.orEmpty().filter { it.isActive && (query.isEmpty() || it.number.matches(query)) }.sortedWith(Line.order)
	}
	val (running, idle) = lines.partition { it.onlineMarkerCount > 0 }
	Screen(
		title = network?.name.orEmpty(),
		search = Search(query, "Rechercher une ligne") { query = it },
		footer = {
			val title = when (selection.size) {
				0 -> "Voir tout le réseau"
				1 -> "Voir la ligne"
				else -> "Voir les ${selection.size} lignes"
			}
			Box(
				Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp).fillMaxWidth().height(48.dp).clip(CircleShape).background(Branding)
					.tappable { model.apply(MapFilter(networkId, selection.sorted())) },
				Alignment.Center,
			) { Text(title, color = Color.White, style = Type.headline) }
		},
	) {
		if (network?.lines == null) item { Loading() }
		val row = @Composable { line: Line ->
			val isSelected = line.id in selection
			val count = line.onlineMarkerCount
			ListRow(
				onClick = {
					if (isSelected) selection -= line.id else if (selection.size < MapFilter.MAXIMUM_LINES) selection += line.id
				},
				minHeight = 63.dp,
				ticks = true,
			) {
				Box(Modifier.widthIn(min = BadgeWidth).semantics { selected = isSelected }) { LineBadge(line, 30.dp) }
				Column(Modifier.weight(1f)) {
					Text(line.label, style = Type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
					if (count > 0) Text(counted(count, "véhicule", "véhicules"), color = palette.secondary, style = Type.caption)
				}
				Symbol(if (isSelected) Symbols.checked else Symbols.unchecked, 24.dp, if (isSelected) palette.accent else palette.secondary)
			}
		}
		section("Lignes en service", items = running, key = { it.id }, separatorInset = insetAfter(BadgeWidth), row = row)
		section("Aucun véhicule ne circule sur ces lignes", items = idle, key = { it.id }, separatorInset = insetAfter(BadgeWidth), row = row)
	}
}

private data class LiveEntry(val id: String, val title: String, val subtitle: String?, val line: Line, val vehicleId: Int?)

/** Ce qui circule sous le filtre actif : véhicules d'une ou plusieurs lignes, trains, ou lignes d'un réseau. */
@Composable
fun LiveLinesView() {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val lines = model.filteredLines
	val network = model.catalog.network(model.filter?.networkId)
	var entries by remember(model.filter) { mutableStateOf<List<LiveEntry>?>(null) }
	ActiveEffect(model.filter) { poll(10) { entries = loadEntries(model) } }

	Screen(
		title = if (lines.isEmpty()) "Lignes en service" else "Véhicules en ligne",
		subtitle = if (lines.size == 1) lines[0].label else network?.name,
		leading = {
			BarButton("Changer de ligne", Symbols.filter) {
				model.navigator.closeSheet()
				model.navigator.isPickingFilter = true
			}
		},
	) {
		val alerts = lines.flatMap { model.live.lineAlerts[it.id].orEmpty() }.distinctBy { it.id }
		if (alerts.isNotEmpty()) {
			item { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { AlertsButton("Perturbations sur la ligne", alerts) } }
		}
		if (lines.isEmpty()) {
			val running = network?.lines.orEmpty().filter { it.onlineMarkerCount > 0 }.sortedWith(Line.order)
			items(running.size, { running[it].id }) { index ->
				val line = running[index]
				Column {
					ListRow(onClick = { model.apply(line.filter) }, horizontalPadding = 16.dp) {
						Box(Modifier.widthIn(min = 56.dp)) { LineBadge(line, 30.dp) }
						Text(line.label, Modifier.weight(1f), style = Type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
						Text("${line.onlineMarkerCount}", color = palette.secondary, style = Type.subheadline.digits)
					}
					PlainSeparator()
				}
			}
			return@Screen
		}
		val loaded = entries
		if (loaded == null) {
			item { Loading() }
			return@Screen
		}
		if (loaded.isEmpty()) message("Aucun véhicule identifiable ne circule sur la ligne.")
		items(loaded.size, { loaded[it].id }) { index ->
			val entry = loaded[index]
			val history = entry.vehicleId?.let { id ->
				SwipeAction("Historique", Symbols.history, Branding) { navigate(Route.Vehicle(id)) }
			}
			Column {
				SwipeRow(trailing = history) {
					ListRow(onClick = { navigate(Route.Journey(entry.id)) }, horizontalPadding = 16.dp) {
						if (lines.size > 1) LineBadge(entry.line, 28.dp, 60.dp)
						Column(Modifier.weight(1f)) {
							Text(entry.title, style = Type.subheadline.semibold)
							entry.subtitle?.let { Text(it, color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
						}
						Symbol(Symbols.locate, 15.dp, palette.tertiary)
					}
				}
				PlainSeparator()
			}
		}
	}
}

private suspend fun loadEntries(model: AppModel): List<LiveEntry> {
	val zone = model.catalog.network(model.filter?.networkId).zoneOrDefault
	return model.filteredLines.flatMap { line ->
		val id = line.id.toString()
		if (line.type == VehicleType.RAIL) {
			val query = positionQuery(model.settings.positionKinds)
			API.tryGet<List<OnlineJourney>>("lines", id, "online-journeys", query = query).orEmpty().map { train ->
				val next = train.monitoredStop?.let { " · $it à ${APIDate.time(train.departureTime, zone)}" }.orEmpty()
				LiveEntry(train.id, train.number ?: "Train", "→ ${train.destination ?: "—"}$next", line, vehicleId = null)
			}
		} else {
			API.tryGet<List<Vehicle>>("lines", id, "online-vehicles").orEmpty().filter { it.isOnline }
				.sortedWith(compareBy(naturalOrder) { it.number })
				.mapNotNull { vehicle ->
					val markerId = vehicle.activity.markerId ?: return@mapNotNull null
					val since = "depuis ${APIDate.time(vehicle.activity.since, zone)}"
					LiveEntry(markerId, "n°${vehicle.number}", listOfNotNull(vehicle.designation, since).joinToString(" · "), line, vehicle.id)
				}
		}
	}.distinctBy { it.id }
}

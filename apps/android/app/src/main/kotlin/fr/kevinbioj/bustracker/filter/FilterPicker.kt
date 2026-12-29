package fr.kevinbioj.bustracker.filter

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.Favorite
import fr.kevinbioj.bustracker.catalog.FavoriteMark
import fr.kevinbioj.bustracker.catalog.FavoriteRow
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineLabel
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkRow
import fr.kevinbioj.bustracker.catalog.networks
import fr.kevinbioj.bustracker.catalog.regions
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.support.plural
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.LocalDismiss
import fr.kevinbioj.bustracker.ui.PrimaryButton
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Search
import fr.kevinbioj.bustracker.ui.StackHost
import fr.kevinbioj.bustracker.ui.section

private sealed interface FilterStep {
	data object Root : FilterStep
	data class Region(val id: Int) : FilterStep
	data class Network(val id: Int) : FilterStep
}

@Composable
fun FilterPicker() {
	val model = LocalModel.current
	var path by remember {
		val networkId = model.filter?.networkId
		val region = model.catalog.region(model.catalog.network(networkId)?.regionId)
		mutableStateOf(listOfNotNull(FilterStep.Root, region?.let { FilterStep.Region(it.id) }, networkId?.let(FilterStep::Network)))
	}
	val open = { step: FilterStep -> path += step }
	StackHost(path, onBack = { path = path.dropLast(1) }) { step ->
		when (step) {
			FilterStep.Root -> NetworkPicker(open)
			is FilterStep.Region -> RegionPicker(step.id, open)
			// Un choix à valider : on en sort par son bouton ou en revenant aux réseaux.
			is FilterStep.Network -> CompositionLocalProvider(LocalDismiss provides null) { LinePicker(step.id) }
		}
	}
}

@Composable
private fun NetworkPicker(open: (FilterStep) -> Unit) {
	val model = LocalModel.current
	var query by remember { mutableStateOf("") }
	val networks = model.networksInCountries
	val favorites = model.settings.favoriteLines
	LaunchedEffect(favorites) { model.catalog.ensureLines(favorites) }
	Screen(
		title = string(R.string.filter_the_map),
		search = Search(query, string(R.string.search_for_a_network_or_city)) { query = it },
	) {
		if (query.isEmpty()) {
			val (regions, others) = model.catalog.byRegion(networks)
			val byNetwork = favorites.mapNotNull(model.catalog::line).filter { it.isActive }.groupBy { it.networkId }
			val lines = networks.flatMap { byNetwork[it.id].orEmpty().sortedWith(Line.order) }
			section(string(R.string.favorite_lines), items = lines, key = { it.id }) { FavoriteLineRow(it) }
			pickableNetworks(string(R.string.favorite_networks), networks.filter { it.id in model.settings.favoriteNetworks }, open)
			regions(regions) { region -> open(FilterStep.Region(region.id)) }
			pickableNetworks(string(R.string.other_networks), others, open)
		} else {
			pickableNetworks(string(R.string.results), networks.filter { it.matches(query) }, open)
		}
	}
}

@Composable
private fun RegionPicker(id: Int, open: (FilterStep) -> Unit) {
	val model = LocalModel.current
	Screen(model.catalog.region(id)?.name.orEmpty()) {
		pickableNetworks(null, model.networksInCountries.filter { it.regionId == id }, open)
	}
}

private fun LazyListScope.pickableNetworks(title: String?, networks: List<Network>, open: (FilterStep) -> Unit) =
	networks(title, networks) { NetworkRow(it) { open(FilterStep.Network(it.id)) } }

@Composable
private fun FavoriteLineRow(line: Line) {
	val model = LocalModel.current
	val favorite = Favorite.Line(line.id)
	FavoriteRow(favorite) { openMenu ->
		ListRow({ model.filterBy(line) }, openMenu, minHeight = 60.dp) {
			LineLabel(line, model.catalog.network(line.networkId)?.name)
			FavoriteMark(favorite)
		}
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
		network?.lines.orEmpty().filter { it.isActive && it.number.matches(query) }.sortedWith(Line.order)
	}
	val (favorites, others) = lines.partition { query.isEmpty() && it.id in model.settings.favoriteLines }
	val (running, idle) = others.partition { it.onlineMarkerCount > 0 }
	Screen(
		title = network?.name.orEmpty(),
		search = Search(query, string(R.string.search_for_a_line)) { query = it },
		footer = {
			val title = when (selection.size) {
				0 -> string(R.string.view_the_whole_network)
				1 -> string(R.string.view_line)
				else -> string(R.string.view_lines, selection.size)
			}
			PrimaryButton(title, Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth()) {
				model.filterBy(MapFilter(networkId, selection))
			}
		},
	) {
		if (network?.lines == null) item { Loading() }
		val row = @Composable { line: Line ->
			val isSelected = line.id in selection
			val favorite = Favorite.Line(line.id)
			val count = line.onlineMarkerCount
			FavoriteRow(favorite) { openMenu ->
				ListRow(
					onClick = {
						if (isSelected) selection -= line.id else if (selection.size < MapFilter.MAXIMUM_LINES) selection += line.id
					},
					onLongClick = openMenu,
					minHeight = 64.dp,
					ticks = true,
					role = Role.Checkbox,
				) {
					LineLabel(line, plural(R.plurals.vehicles_count, count).takeIf { count > 0 })
					FavoriteMark(favorite)
					Checkbox(isSelected, onCheckedChange = null)
				}
			}
		}
		section(string(R.string.favorite_lines), items = favorites, key = { it.id }, row = row)
		section(string(R.string.lines_in_service), items = running, key = { it.id }, row = row)
		section(string(R.string.no_vehicle_is_running_on_these_lines), items = idle, key = { it.id }, row = row)
	}
}

package fr.kevinbioj.bustracker.filter

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkLabel
import fr.kevinbioj.bustracker.catalog.NetworkLogoWidth
import fr.kevinbioj.bustracker.fleet.regions
import fr.kevinbioj.bustracker.settings.FavoriteMark
import fr.kevinbioj.bustracker.settings.FavoriteRow
import fr.kevinbioj.bustracker.support.counted
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.LocalDismiss
import fr.kevinbioj.bustracker.ui.PrimaryButton
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Search
import fr.kevinbioj.bustracker.ui.StackHost
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.insetAfter
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold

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

private val BadgeWidth = 52.dp

@Composable
private fun NetworkPicker(open: (FilterStep) -> Unit) {
	val model = LocalModel.current
	var query by remember { mutableStateOf("") }
	val networks = model.networksInCountries
	val favorites = model.settings.favoriteLines
	LaunchedEffect(favorites) { model.catalog.ensureLines(favorites) }
	Screen(
		title = "Filtrer la carte",
		search = Search(query, "Rechercher un réseau ou une ville") { query = it },
	) {
		if (query.isEmpty()) {
			val byRegion = model.catalog.byRegion(networks)
			val byNetwork = favorites.mapNotNull(model.catalog::line).filter { it.isActive }.groupBy { it.networkId }
			val lines = networks.flatMap { byNetwork[it.id].orEmpty().sortedWith(Line.order) }
			section("Lignes favorites", items = lines, key = { it.id }, separatorInset = insetAfter(BadgeWidth)) { FavoriteLineRow(it) }
			networks("Réseaux favoris", networks.filter(model.settings::isFavorite), open)
			regions(byRegion) { region -> open(FilterStep.Region(region.id)) }
			networks("Autres réseaux", byRegion[null].orEmpty(), open)
		} else {
			networks("Résultats", networks.filter { it.matches(query) }, open)
		}
	}
}

@Composable
private fun RegionPicker(id: Int, open: (FilterStep) -> Unit) {
	val model = LocalModel.current
	Screen(model.catalog.region(id)?.name.orEmpty()) {
		networks(null, model.networksInCountries.filter { it.regionId == id }, open)
	}
}

private fun LazyListScope.networks(title: String?, networks: List<Network>, open: (FilterStep) -> Unit) =
	section(title, items = networks, key = { it.id }, separatorInset = insetAfter(NetworkLogoWidth)) { network ->
		val settings = LocalModel.current.settings
		val isFavorite = settings.isFavorite(network)
		FavoriteRow(isFavorite, { settings.toggleFavorite(network) }) { openMenu ->
			ListRow({ open(FilterStep.Network(network.id)) }, openMenu, hasChevron = true, minHeight = 60.dp) {
				NetworkLabel(network)
				if (isFavorite) FavoriteMark()
			}
		}
	}

@Composable
private fun FavoriteLineRow(line: Line) {
	val model = LocalModel.current
	FavoriteRow(true, { model.settings.toggleFavorite(line) }) { openMenu ->
		ListRow({ model.filterBy(line) }, openMenu, minHeight = 60.dp) {
			Box(Modifier.widthIn(min = BadgeWidth)) { LineBadge(line, 30.dp) }
			Column(Modifier.weight(1f)) {
				Text(line.label, style = Type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
				model.catalog.network(line.networkId)?.let {
					Text(it.name, color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
			FavoriteMark()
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
	val (favorites, others) = lines.partition { query.isEmpty() && model.settings.isFavorite(it) }
	val (running, idle) = others.partition { it.onlineMarkerCount > 0 }
	Screen(
		title = network?.name.orEmpty(),
		search = Search(query, "Rechercher une ligne") { query = it },
		footer = {
			val title = when (selection.size) {
				0 -> "Voir tout le réseau"
				1 -> "Voir la ligne"
				else -> "Voir les ${selection.size} lignes"
			}
			PrimaryButton(title, Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp).fillMaxWidth()) {
				model.filterBy(MapFilter(networkId, selection.sorted()))
			}
		},
	) {
		if (network?.lines == null) item { Loading() }
		val row = @Composable { line: Line ->
			val isSelected = line.id in selection
			val isFavorite = model.settings.isFavorite(line)
			val count = line.onlineMarkerCount
			FavoriteRow(isFavorite, { model.settings.toggleFavorite(line) }) { openMenu ->
				ListRow(
					onClick = {
						if (isSelected) selection -= line.id else if (selection.size < MapFilter.MAXIMUM_LINES) selection += line.id
					},
					onLongClick = openMenu,
					minHeight = 63.dp,
					ticks = true,
				) {
					Box(Modifier.widthIn(min = BadgeWidth).semantics { selected = isSelected }) { LineBadge(line, 30.dp) }
					Column(Modifier.weight(1f)) {
						Text(line.label, style = Type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
						if (count > 0) Text(counted(count, "véhicule", "véhicules"), color = palette.secondary, style = Type.caption)
					}
					if (isFavorite) FavoriteMark()
					Symbol(if (isSelected) Symbols.checked else Symbols.unchecked, 24.dp, if (isSelected) palette.accent else palette.secondary)
				}
			}
		}
		section("Lignes favorites", items = favorites, key = { it.id }, separatorInset = insetAfter(BadgeWidth), row = row)
		section("Lignes en service", items = running, key = { it.id }, separatorInset = insetAfter(BadgeWidth), row = row)
		section("Aucun véhicule ne circule sur ces lignes", items = idle, key = { it.id }, separatorInset = insetAfter(BadgeWidth), row = row)
	}
}

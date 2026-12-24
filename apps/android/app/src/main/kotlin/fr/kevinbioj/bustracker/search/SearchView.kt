package fr.kevinbioj.bustracker.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.fleet.LineRow
import fr.kevinbioj.bustracker.fleet.networks
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.RowSymbol
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Search
import fr.kevinbioj.bustracker.ui.SectionHeader
import fr.kevinbioj.bustracker.ui.SymbolInset
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section
import kotlinx.coroutines.delay

@Composable
fun SearchView() {
	val model = LocalModel.current
	var query by remember { mutableStateOf("") }
	var places by remember { mutableStateOf(emptyList<PlaceSearch.Place>()) }
	val favorites = model.settings.favoriteNetworks
	val searched = (favorites + listOfNotNull(model.filter?.networkId)).sorted()
	ActiveEffect(searched) { model.catalog.ensureNetworks(searched.toSet()) }
	LaunchedEffect(query) {
		// Une requête par mot saisi suffit, pas une par lettre.
		delay(250)
		places = PlaceSearch.search(query)
	}

	val networks = model.networksInCountries
	val hasSuggestions = networks.any(model.settings::isFavorite)
	Screen(
		title = "Recherche",
		isLarge = true,
		isGrouped = query.isNotEmpty() || hasSuggestions,
		search = Search(query, "Réseau, ligne ou lieu") { query = it },
		overlay = if (query.isEmpty() && !hasSuggestions) {
			{ Unavailable("Rechercher", Symbols.search, "Un réseau, une ville, une adresse, ou une ligne de vos réseaux favoris.") }
		} else {
			null
		},
	) {
		if (query.isEmpty()) {
			networks("Réseaux favoris", networks.filter(model.settings::isFavorite))
			return@Screen
		}
		networks("Réseaux", networks.filter { it.matches(query) }.take(8))
		val lines = searched.flatMap { id ->
			model.catalog.network(id)?.lines.orEmpty().filter { it.isActive && it.number.matches(query) }
		}.take(12)
		if (lines.isNotEmpty()) item { SectionHeader("Lignes") }
		items(lines, { "line-${it.id}" }) { LineRow(it) }
		section("Lieux", items = places, key = null, separatorInset = SymbolInset) { place ->
			ListRow(onClick = { model.showOnMap(place.coordinate) }) {
				RowSymbol(Symbols.place)
				Column(Modifier.weight(1f)) {
					Text(place.title, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
					if (place.subtitle.isNotEmpty()) {
						Text(place.subtitle, color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
					}
				}
			}
		}
	}
}

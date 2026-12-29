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
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.Catalog
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkRow
import fr.kevinbioj.bustracker.catalog.isFavorite
import fr.kevinbioj.bustracker.catalog.networks
import fr.kevinbioj.bustracker.fleet.LineCard
import fr.kevinbioj.bustracker.stops.FavoriteStop
import fr.kevinbioj.bustracker.stops.StopResult
import fr.kevinbioj.bustracker.stops.StopResultRow
import fr.kevinbioj.bustracker.stops.StopSearch
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.support.retry
import fr.kevinbioj.bustracker.support.searchWords
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.RowSymbol
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Search
import fr.kevinbioj.bustracker.ui.SectionHeader
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.section
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Un mot courant (« bus ») désigne trop de réseaux pour en charger toutes les lignes. */
private const val MAXIMUM_NAMED_NETWORKS = 15

/** En deçà, la carte montre trop de pays pour dire ce qui intéresse l'utilisateur. */
private const val SURROUNDINGS_ZOOM = 8.0

/** Réseaux que la recherche nomme et ce qu'elle leur demande, le mieux désigné d'abord. */
private fun List<Network>.namedIn(query: String): List<Pair<Int, String>> =
	mapNotNull { network -> network.requestIn(query)?.let { network.id to it } }
		.sortedBy { (_, request) -> request.length }
		.take(MAXIMUM_NAMED_NETWORKS)

/** Lignes répondant à ce qui est demandé à chaque réseau ; avant tout, celles dont c'est le numéro exact. */
private fun Catalog.linesMatching(requests: List<Pair<Int, String>>): List<Line> {
	val (exact, others) = requests.flatMap { (id, request) ->
		val words = request.searchWords()
		network(id)?.lines.orEmpty()
			.filter { it.isActive && it.number.matches(request) }
			.map { it to (it.number.searchWords() == words) }
	}.partition { (_, isExact) -> isExact }
	return (exact + others).map { (line, _) -> line }.distinctBy { it.id }
}

@Composable
private fun FoundNetworkRow(network: Network) {
	val model = LocalModel.current
	NetworkRow(network) { model.showNetworkOnMap(network.id) }
}

@Composable
fun SearchView() {
	val model = LocalModel.current
	var query by remember { mutableStateOf("") }
	var places by remember { mutableStateOf(emptyList<PlaceSearch.Place>()) }
	var stops by remember { mutableStateOf(emptyList<StopResult>()) }
	val (stations, platforms) = model.settings.run { favoriteStops to favoritePlatforms }
	var favoriteStops by remember { mutableStateOf(emptyList<FavoriteStop>()) }
	ActiveEffect(stations, platforms) {
		favoriteStops = retry(seconds = 5) { StopSearch.favorites(stations, platforms) }
	}
	val searched = (model.settings.favoriteNetworks + listOfNotNull(model.filter?.networkId)).sorted()
	ActiveEffect(searched) { model.catalog.ensureNetworks(searched.toSet()) }
	var userPosition by remember { mutableStateOf<Coordinate?>(null) }
	// Le relevé peut prendre quelques secondes : la recherche ne l'attend pas, et reprend quand il arrive.
	ActiveEffect(model.location.isAuthorized) { userPosition = model.location.coordinate() }
	LaunchedEffect(query, userPosition) {
		// Une requête par mot saisi suffit, pas une par lettre.
		delay(250)
		launch { model.catalog.ensureNetworks(model.networksInCountries.namedIn(query).map { (id, _) -> id }.toSet()) }
		// Si la position de l'utilisateur est inconnue, ce que montre la carte.
		val near = userPosition ?: model.map.camera.viewport?.takeIf { it.zoom >= SURROUNDINGS_ZOOM }?.viewpoint?.center
		launch { stops = StopSearch.search(query, model.settings.countries, near) }
		places = PlaceSearch.search(query, near)
	}

	val networks = model.networksInCountries
	val favoriteNetworks = networks.filter { it.id in model.settings.favoriteNetworks }
	val hasSuggestions = model.settings.favoriteStations.isNotEmpty() || favoriteNetworks.isNotEmpty()
	Screen(
		title = null,
		isGrouped = query.isNotEmpty() || hasSuggestions,
		search = Search(query, string(R.string.network_line_stop_or_place)) { query = it },
		overlay = if (query.isEmpty() && !hasSuggestions) {
			{ Unavailable(string(R.string.search_prompt), Symbols.search, string(R.string.search_hint)) }
		} else {
			null
		},
	) {
		if (query.isEmpty()) {
			section(string(R.string.favorite_stops), items = favoriteStops.filter { model.settings.isFavorite(it.favorite) }, key = { it.favorite.toString() }) {
				StopResultRow(it.stop, it.favorite)
			}
			networks(string(R.string.favorite_networks), favoriteNetworks) { FoundNetworkRow(it) }
			return@Screen
		}
		networks(string(R.string.networks), networks.filter { it.matches(query) }.take(8)) { FoundNetworkRow(it) }
		val lines = model.catalog.linesMatching(networks.namedIn(query) + searched.map { it to query }).take(12)
		if (lines.isNotEmpty()) item { SectionHeader(string(R.string.lines)) }
		items(lines, { "line-${it.id}" }) { line -> LineCard(line, onClick = { model.showOnMap(line) }, showsNetwork = true) }
		section(string(R.string.stops), items = stops, key = { it.ref }) { StopResultRow(it) }
		section(string(R.string.places), items = places, key = null) { place ->
			ListRow(onClick = { model.showOnMap(place.coordinate) }) {
				RowSymbol(Symbols.place)
				Column(Modifier.weight(1f)) {
					Text(place.title, style = Type.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
					if (place.subtitle.isNotEmpty()) {
						Text(place.subtitle, color = scheme.onSurfaceVariant, style = Type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
					}
				}
			}
		}
	}
}

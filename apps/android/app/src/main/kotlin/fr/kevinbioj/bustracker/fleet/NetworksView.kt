package fr.kevinbioj.bustracker.fleet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.networks
import fr.kevinbioj.bustracker.catalog.regions
import fr.kevinbioj.bustracker.ui.BarMenu
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.PrimaryButton
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Unavailable
import kotlinx.coroutines.launch

private val AppModel.displayedNetworks: List<Network>
	get() = networksInCountries.filter { it.hasVehiclesFeature || !settings.onlyNetworksWithHistory }

@Composable
fun NetworksView() {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val scope = rememberCoroutineScope()
	val settings = model.settings
	val networks = model.displayedNetworks
	val (regions, others) = model.catalog.byRegion(networks)

	Screen(
		title = "Données",
		isLarge = true,
		isGrouped = true,
		trailing = {
			BarMenu("Réseaux à afficher", Symbols.filter) {
				for ((value, label) in listOf(true to "Réseaux avec historique", false to "Tous les réseaux")) {
					MenuItem(label, isChecked = settings.onlyNetworksWithHistory == value) { settings.onlyNetworksWithHistory = value }
				}
			}
		},
		onRefresh = model::load,
		overlay = when {
			model.catalog.failed -> ({
				Unavailable("Données indisponibles", Symbols.offline) { PrimaryButton("Réessayer") { scope.launch { model.load() } } }
			})
			model.catalog.networks.isEmpty() -> ({ Loading() })
			else -> null
		},
	) {
		networks("Réseaux favoris", networks.filter { it.id in settings.favoriteNetworks }) { BrowsedNetworkRow(it) }
		regions(
			regions,
			if (settings.onlyNetworksWithHistory) "Seuls les réseaux avec historique des véhicules sont affichés."
			else "Les réseaux sans historique des véhicules apparaissent en grisé.",
		) { region -> navigate(Route.Region(region.id)) }
		networks("Autres réseaux", others) { BrowsedNetworkRow(it) }
	}
}

@Composable
fun RegionView(id: Int) {
	val model = LocalModel.current
	Screen(model.catalog.region(id)?.name.orEmpty(), isLarge = true, isGrouped = true) {
		networks(null, model.displayedNetworks.filter { it.regionId == id }) { BrowsedNetworkRow(it) }
	}
}

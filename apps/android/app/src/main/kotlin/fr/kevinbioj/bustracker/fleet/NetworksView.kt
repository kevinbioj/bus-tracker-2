package fr.kevinbioj.bustracker.fleet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.TabRoute
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.networks
import fr.kevinbioj.bustracker.catalog.regions
import fr.kevinbioj.bustracker.support.string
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
		title = string(R.string.data),
		isLarge = true,
		isGrouped = true,
		actions = {
			BarMenu(string(R.string.networks_to_show), Symbols.filter) {
				for ((value, label) in listOf(true to string(R.string.networks_with_history), false to string(R.string.all_networks))) {
					MenuItem(label, isChecked = settings.onlyNetworksWithHistory == value) { settings.onlyNetworksWithHistory = value }
				}
			}
		},
		onRefresh = model::load,
		overlay = when {
			model.catalog.failed -> ({
				Unavailable(string(R.string.data_unavailable), Symbols.offline) { PrimaryButton(string(R.string.try_again)) { scope.launch { model.load() } } }
			})
			model.catalog.networks.isEmpty() -> ({ Loading() })
			else -> null
		},
	) {
		networks(string(R.string.favorite_networks), networks.filter { it.id in settings.favoriteNetworks }) { BrowsedNetworkRow(it) }
		regions(
			regions,
			if (settings.onlyNetworksWithHistory) string(R.string.networks_with_history_only)
			else string(R.string.networks_without_history_greyed),
		) { region -> navigate(TabRoute.Region(region.id)) }
		networks(string(R.string.other_networks), others) { BrowsedNetworkRow(it) }
	}
}

@Composable
fun RegionView(id: Int) {
	val model = LocalModel.current
	Screen(model.catalog.region(id)?.name.orEmpty(), isLarge = true, isGrouped = true) {
		networks(null, model.displayedNetworks.filter { it.regionId == id }) { BrowsedNetworkRow(it) }
	}
}

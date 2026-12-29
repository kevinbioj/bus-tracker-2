package fr.kevinbioj.bustracker.fleet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkRow
import fr.kevinbioj.bustracker.catalog.zoneOrDefault
import fr.kevinbioj.bustracker.support.plural
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Branding
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.MenuRow
import fr.kevinbioj.bustracker.ui.SwipeAction
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type

/** Réseau dont on ouvre les données. Grisé, il n'a pas d'historique de ses véhicules. */
@Composable
fun BrowsedNetworkRow(network: Network) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val showOnMap = { model.showNetworkOnMap(network.id) }
	NetworkRow(
		network, isDimmed = !network.hasVehiclesFeature,
		trailing = mapAction(showOnMap),
		menu = { MenuItem(string(R.string.view_the_whole_network), Symbols.mapOutline, onClick = showOnMap) },
	) { navigate(Route.Network(network.id)) }
}

@Composable
private fun mapAction(onClick: () -> Unit) = SwipeAction(string(R.string.map), Symbols.map, Branding, onClick)

@Composable
fun LineRow(line: Line) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val showOnMap = { model.showOnMap(line) }
	MenuRow(trailing = mapAction(showOnMap), menu = { MenuItem(string(R.string.view_on_the_map), Symbols.mapOutline, onClick = showOnMap) }) { openMenu ->
		LineCard(line, onClick = { navigate(Route.Line(line.id)) }, onLongClick = openMenu)
	}
}

/** `showsNetwork` : parmi des lignes de plusieurs réseaux, le sien importe plus que ses véhicules en ligne. */
@Composable
fun LineCard(line: Line, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, showsNetwork: Boolean = false) {
	val network = LocalModel.current.catalog.network(line.networkId)
	ColoredCard(line, onClick = onClick, onLongClick = onLongClick) {
		Box(Modifier.widthIn(min = 52.dp), Alignment.Center) { LineBadge(line, 38.dp, 88.dp) }
		Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
			Text(line.label, style = Type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text(
				network?.name?.takeIf { showsNetwork }
					?: line.archivedLabel(network.zoneOrDefault)
					?: plural(R.plurals.vehicles_online, line.onlineVehicleCount),
				style = Type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
			)
		}
	}
}

package fr.kevinbioj.bustracker.fleet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkLabel
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.catalog.NetworkLogoWidth
import fr.kevinbioj.bustracker.catalog.Region
import fr.kevinbioj.bustracker.catalog.zoneOrDefault
import fr.kevinbioj.bustracker.filter.MapFilter
import fr.kevinbioj.bustracker.settings.FavoriteMark
import fr.kevinbioj.bustracker.settings.FavoriteRow
import fr.kevinbioj.bustracker.support.counted
import fr.kevinbioj.bustracker.ui.Branding
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.MenuRow
import fr.kevinbioj.bustracker.ui.SwipeAction
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.insetAfter
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold

@Composable
private fun mapAction(onClick: () -> Unit) = SwipeAction("Carte", Symbols.map, Branding, onClick)

fun LazyListScope.networks(header: String?, networks: List<Network>) =
	section(header, items = networks, key = { it.id }, separatorInset = insetAfter(NetworkLogoWidth)) { network ->
		val model = LocalModel.current
		val navigate = LocalNavigate.current
		val isFavorite = model.settings.isFavorite(network)
		val showOnMap = { model.showOnMap(MapFilter(network.id)) }
		FavoriteRow(
			isFavorite, { model.settings.toggleFavorite(network) },
			trailing = mapAction(showOnMap),
			menu = { MenuItem("Voir tout le réseau", Symbols.mapOutline, onClick = showOnMap) },
		) { openMenu ->
			Box(Modifier.alpha(if (network.hasVehiclesFeature) 1f else 0.6f)) {
				ListRow({ navigate(Route.Network(network.id)) }, openMenu, hasChevron = true, minHeight = 60.dp) {
					NetworkLabel(network)
					if (isFavorite) FavoriteMark()
				}
			}
		}
	}

fun LazyListScope.regions(byRegion: Map<Region?, List<Network>>, footer: String? = null, open: (Region) -> Unit) =
	section("Régions", footer, byRegion.keys.filterNotNull(), key = { it.id }) { region -> RegionRow(region, byRegion.getValue(region)) { open(region) } }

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
fun LineRow(line: Line) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val zone = model.catalog.network(line.networkId).zoneOrDefault
	val showOnMap = { model.showOnMap(line) }
	MenuRow(trailing = mapAction(showOnMap), menu = { MenuItem("Voir sur la carte", Symbols.mapOutline, onClick = showOnMap) }) { openMenu ->
		ColoredCard(line, onClick = { navigate(Route.Line(line.id)) }, onLongClick = openMenu) {
			Box(Modifier.widthIn(min = 52.dp), Alignment.Center) { LineBadge(line, 38.dp, 88.dp) }
			Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
				Text(line.label, style = Type.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(
					line.archivedLabel(zone) ?: counted(line.onlineVehicleCount, "véhicule en ligne", "véhicules en ligne"),
					style = Type.subheadline,
				)
			}
		}
	}
}

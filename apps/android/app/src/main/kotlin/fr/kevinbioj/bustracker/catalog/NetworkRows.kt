package fr.kevinbioj.bustracker.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.support.counted
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.SwipeAction
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.insetAfter
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold

private val LogoWidth = 58.dp

fun LazyListScope.networks(title: String?, networks: List<Network>, row: @Composable (Network) -> Unit) =
	section(title, items = networks, key = { it.id }, separatorInset = insetAfter(LogoWidth), row = row)

@Composable
fun NetworkRow(
	network: Network,
	hasChevron: Boolean = false,
	isDimmed: Boolean = false,
	trailing: SwipeAction? = null,
	menu: @Composable () -> Unit = {},
	onClick: () -> Unit,
) {
	val favorite = Favorite.Network(network.id)
	FavoriteRow(favorite, trailing, menu) { openMenu ->
		Box(Modifier.alpha(if (isDimmed) 0.6f else 1f)) {
			ListRow(onClick, openMenu, hasChevron, minHeight = 60.dp) {
				NetworkLogo(network, Modifier.size(LogoWidth, 36.dp))
				Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
					Text(network.name, style = Type.body.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
					network.authority?.let { Text(it, color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
				}
				FavoriteMark(favorite)
			}
		}
	}
}

fun LazyListScope.regions(regions: List<RegionNetworks>, footer: String? = null, open: (Region) -> Unit) =
	section("Régions", footer, regions, key = { it.region.id }) { (region, networks) -> RegionRow(region, networks) { open(region) } }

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

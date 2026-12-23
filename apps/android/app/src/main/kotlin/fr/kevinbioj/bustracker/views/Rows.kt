package fr.kevinbioj.bustracker.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.MapFilter
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.app.filter
import fr.kevinbioj.bustracker.data.API
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.Network
import fr.kevinbioj.bustracker.support.counted
import fr.kevinbioj.bustracker.ui.Branding
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Menu
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.SwipeAction
import fr.kevinbioj.bustracker.ui.SwipeRow
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.insetAfter
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.share
import fr.kevinbioj.bustracker.ui.tappable

private val favoriteColor = Color(0xFFFFCC00)

@Composable
fun NetworkNames(network: Network, modifier: Modifier = Modifier) {
	Column(modifier, Arrangement.spacedBy(1.dp)) {
		Text(network.name, style = Type.body.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
		network.authority?.let { Text(it, color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
	}
}

private val LogoWidth = 58.dp

/** Section de réseaux. [key] distingue celles d'une même liste où un réseau peut figurer deux fois. */
fun LazyListScope.networks(header: String?, networks: List<Network>, key: String = "network") =
	section(header, items = networks, key = { "$key-${it.id}" }, separatorInset = insetAfter(LogoWidth)) { NetworkRow(it) }

/** Rangée d'un réseau : glisser pour le mettre en favori ou le voir sur la carte, appui long pour le reste. */
@Composable
private fun NetworkRow(network: Network) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val context = LocalContext.current
	val isFavorite = network.id in model.settings.favoriteNetworks
	var isMenuOpen by remember { mutableStateOf(false) }
	val star = if (isFavorite) Symbols.starOutline else Symbols.star
	SwipeRow(
		leading = SwipeAction("Favori", star, favoriteColor) { model.settings.toggleFavorite(network.id) },
		trailing = SwipeAction("Carte", Symbols.mapOutline, Branding) { model.showOnMap(MapFilter(network.id)) },
	) {
		Box(Modifier.alpha(if (network.hasVehiclesFeature) 1f else 0.6f)) {
			ListRow({ navigate(Route.Network(network.id)) }, { isMenuOpen = true }, hasChevron = true, minHeight = 60.dp) {
				NetworkLogo(network, Modifier.size(LogoWidth, 36.dp))
				NetworkNames(network, Modifier.weight(1f))
				if (isFavorite) Symbol(Symbols.star, 16.dp, favoriteColor)
			}
			Menu(isMenuOpen, { isMenuOpen = false }) {
				MenuItem("Voir tout le réseau", Symbols.mapOutline) {
					isMenuOpen = false
					model.showOnMap(MapFilter(network.id))
				}
				MenuItem(if (isFavorite) "Retirer des favoris" else "Mettre en favori", star) {
					isMenuOpen = false
					model.settings.toggleFavorite(network.id)
				}
				MenuItem("Partager", Symbols.share) {
					isMenuOpen = false
					context.share(API.page("data/networks/${network.id}"))
				}
			}
		}
	}
}

/** Carte pleine largeur aux couleurs d'une ligne, comme dans les listes de la version web. */
@Composable
fun ColoredCard(
	line: Line?,
	minHeight: Dp = 64.dp,
	gap: Dp = 6.dp,
	spacing: Dp = 12.dp,
	radius: Dp = 12.dp,
	onClick: (() -> Unit)? = null,
	onLongClick: (() -> Unit)? = null,
	content: @Composable RowScope.() -> Unit,
) {
	CompositionLocalProvider(LocalContentColor provides (line?.foreground ?: palette.label)) {
		Row(
			Modifier.padding(horizontal = 16.dp, vertical = gap / 2).fillMaxWidth().clip(RoundedCornerShape(radius))
				.background(line?.background ?: palette.fill)
				.then(if (onClick != null) Modifier.tappable(onLongClick = onLongClick, onClick = onClick) else Modifier)
				.defaultMinSize(minHeight = minHeight).padding(horizontal = 12.dp, vertical = 4.dp),
			Arrangement.spacedBy(spacing),
			Alignment.CenterVertically,
			content,
		)
	}
}

@Composable
fun LineRow(line: Line) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val context = LocalContext.current
	var isMenuOpen by remember { mutableStateOf(false) }
	val count = line.onlineVehicleCount
	val showOnMap = { line.filter?.let(model::showOnMap) ?: Unit }
	SwipeRow(trailing = SwipeAction("Carte", Symbols.mapOutline, Branding, showOnMap)) {
		Box {
			ColoredCard(line, onClick = { navigate(Route.Line(line.id)) }, onLongClick = { isMenuOpen = true }) {
				Box(Modifier.widthIn(min = 52.dp), Alignment.Center) { LineBadge(line, 38.dp, 88.dp) }
				Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
					Text(line.label, style = Type.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
					Text(
						if (line.isActive) counted(count, "véhicule en ligne", "véhicules en ligne") else "Archivée",
						style = Type.subheadline,
					)
				}
			}
			Menu(isMenuOpen, { isMenuOpen = false }) {
				MenuItem("Voir sur la carte", Symbols.mapOutline) {
					isMenuOpen = false
					showOnMap()
				}
				MenuItem("Partager", Symbols.share) {
					isMenuOpen = false
					context.share(API.page("data/lines/${line.id}"))
				}
			}
		}
	}
}


package fr.kevinbioj.bustracker.views

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.app.AppTab
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.support.counted
import fr.kevinbioj.bustracker.ui.Backdrop
import fr.kevinbioj.bustracker.ui.Badge
import fr.kevinbioj.bustracker.ui.Detent
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.glass
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable

private val BarHeight = 62.dp
private val AccessoryHeight = 48.dp
private val Gap = 8.dp
private val SideMargin = 21.dp
private val MinimizedMargin = 28.dp
private val Shadow = 12.dp

/** Au-dessus de la barre de gestes ou des trois boutons du système. */
@Composable
private fun bottomMargin(): Dp = maxOf(SideMargin, WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 2.dp)

/** Place que prend la barre en bas de l'écran, surmontée ou non du filtre actif. */
@Composable
fun tabBarHeight(hasAccessory: Boolean): Dp = bottomMargin() + BarHeight + if (hasAccessory) Gap + AccessoryHeight else 0.dp

/**
 * Barre flottante, surmontée du filtre actif. Quand une liste défile, elle se réduit à l'onglet courant et à la
 * recherche, entre lesquels vient se loger le filtre.
 */
@Composable
fun TabBar(model: AppModel, backdrop: Backdrop, isMinimized: Boolean, expand: () -> Unit) {
	val navigator = model.navigator
	val bottom = bottomMargin()
	val progress by animateFloatAsState(if (isMinimized) 1f else 0f, spring(dampingRatio = 0.85f, stiffness = 380f), label = "tabBar")
	val fraction = progress.coerceIn(0f, 1f)
	BoxWithConstraints(Modifier.fillMaxWidth().height(tabBarHeight(hasAccessory = true) + Shadow)) {
		val margin = lerp(SideMargin, MinimizedMargin, fraction)
		val full = maxWidth - SideMargin * 2
		val height = lerp(BarHeight, AccessoryHeight, fraction)
		// Réduite, la barre reste centrée à la même hauteur.
		val rise = bottom + lerp(0.dp, (BarHeight - AccessoryHeight) / 2, fraction)
		val base = Modifier.align(Alignment.BottomStart).offset(y = -rise)

		if (fraction > 0) {
			Box(
				Modifier.align(Alignment.BottomEnd).offset(x = -margin, y = -rise).alpha(fraction)
					.size(AccessoryHeight).glass(CircleShape, backdrop)
					.tappable { navigator.tab = AppTab.SEARCH }.semantics { contentDescription = AppTab.SEARCH.title },
				Alignment.Center,
			) { Symbol(Symbols.search, 28.dp) }
		}

		Box(base.offset(x = margin).size(lerp(full, AccessoryHeight, fraction), height).glass(CircleShape, backdrop)) {
			if (fraction < 1) {
				Tabs(model, Modifier.alpha((1 - fraction * 2).coerceAtLeast(0f)).width(full))
			}
			if (fraction > 0) {
				Box(
					Modifier.fillMaxSize().alpha(fraction).tappable(onClick = expand).semantics { contentDescription = navigator.tab.title },
					Alignment.Center,
				) { Symbol(navigator.tab.symbol, 26.dp, palette.accent) }
			}
		}

		// Entre les deux boutons de la barre réduite.
		val accessoryMargin = MinimizedMargin + AccessoryHeight + 12.dp
		AnimatedVisibility(
			model.filter != null,
			base.offset(x = lerp(SideMargin, accessoryMargin, fraction), y = lerp(-BarHeight - Gap, 0.dp, fraction)),
			enter = fadeIn(), exit = fadeOut(),
		) {
			Box(Modifier.size(lerp(full, maxWidth - accessoryMargin * 2, fraction), AccessoryHeight).glass(CircleShape, backdrop)) { FilterAccessory(model) }
		}
	}
}

@Composable
private fun Tabs(model: AppModel, modifier: Modifier) {
	val navigator = model.navigator
	BoxWithConstraints(modifier.height(BarHeight).padding(4.dp)) {
		val width = maxWidth / AppTab.entries.size
		val height = maxHeight
		val offset by animateDpAsState(width * navigator.tab.ordinal, spring(dampingRatio = 0.8f, stiffness = 420f), label = "tab")
		Box(Modifier.offset(x = offset).size(width, height).background(palette.label.copy(alpha = 0.08f), CircleShape))
		Row {
			for (tab in AppTab.entries) {
				val isSelected = tab == navigator.tab
				val color = if (isSelected) palette.accent else palette.label
				Column(
					Modifier.size(width, height).tappable {
						// Toucher l'onglet courant ramène à sa racine.
						if (isSelected) navigator.open(tab) else navigator.tab = tab
					}.semantics { selected = isSelected },
					Arrangement.Center,
					Alignment.CenterHorizontally,
				) {
					Box {
						Symbol(tab.symbol, 27.dp, color)
						val count = if (tab == AppTab.SETTINGS) model.unreadCount else 0
						if (count > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-4).dp)) { Badge(count) }
					}
					Text(tab.title, color = color, style = Type.caption2.semibold.copy(fontSize = 10.sp, lineHeight = 12.sp), maxLines = 1)
				}
			}
		}
	}
}

/** Le filtre actif, posé sur la barre d'onglets comme le lecteur d'une app de musique. */
@Composable
private fun FilterAccessory(model: AppModel) {
	val network = model.catalog.network(model.filter?.networkId)
	val lines = model.filteredLines
	Row(
		Modifier.fillMaxSize().padding(horizontal = 14.dp),
		Arrangement.spacedBy(10.dp),
		Alignment.CenterVertically,
	) {
		Row(
			Modifier.weight(1f).tappable {
				model.navigator.tab = AppTab.MAP
				model.navigator.openSheet(Route.LiveLines, Detent.MEDIUM)
			},
			Arrangement.spacedBy(10.dp),
			Alignment.CenterVertically,
		) {
			if (lines.isEmpty()) NetworkLogo(network, Modifier.size(40.dp, 26.dp))
			else for (line in lines.take(3)) key(line.id) { LineBadge(line, 26.dp, 64.dp) }
			Column {
				Text(
					if (lines.size > 1) "${lines.size} lignes" else network?.name.orEmpty(),
					style = Type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
				model.filterCount?.let { count ->
					Text(
						counted(count, "véhicule affiché", "véhicules affichés"),
						color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
					)
				}
			}
		}
		Symbol(Symbols.clear, 24.dp, palette.secondary, Modifier.tappable { model.apply(null) }, "Retirer le filtre")
	}
}

package fr.kevinbioj.bustracker.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.filter.FilterAccessory
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.scheme

private val BarHeight = 64.dp
private val AccessoryHeight = 60.dp
private val Gap = 8.dp

@Composable
fun tabBarHeight(hasAccessory: Boolean): Dp =
	WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + BarHeight + if (hasAccessory) Gap + AccessoryHeight else 0.dp

/** Barre de navigation, surmontée du filtre actif. */
@Composable
fun TabBar(modifier: Modifier = Modifier) {
	val model = LocalModel.current
	val navigator = model.navigator
	Column(modifier.fillMaxWidth()) {
		AnimatedVisibility(model.filter != null, enter = fadeIn(), exit = fadeOut()) {
			Surface(
				Modifier.padding(horizontal = 12.dp).padding(bottom = Gap).fillMaxWidth().height(AccessoryHeight),
				shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerHigh, shadowElevation = 3.dp,
			) { FilterAccessory() }
		}
		ShortNavigationBar {
			for (tab in AppTab.entries) {
				val isSelected = tab == navigator.tab
				ShortNavigationBarItem(
					selected = isSelected,
					onClick = { if (isSelected) navigator.open(tab) else navigator.tab = tab },
					icon = {
						val count = if (tab == AppTab.SETTINGS) model.unreadCount else 0
						BadgedBox({ if (count > 0) Badge { Text("$count") } }) { Symbol(if (isSelected) tab.symbol else tab.outline, 24.dp) }
					},
					label = { Text(tab.title, maxLines = 1) },
				)
			}
		}
	}
}

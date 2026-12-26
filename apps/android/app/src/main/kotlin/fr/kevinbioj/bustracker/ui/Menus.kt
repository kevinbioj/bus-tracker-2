package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

private val LocalCloseMenu = staticCompositionLocalOf<() -> Unit> { {} }

/** Menu déroulant, posé à côté de ce qui l'ouvre ; y choisir quelque chose le referme. */
@Composable
fun Menu(isOpen: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
	DropdownMenu(
		isOpen, onDismiss, Modifier.widthIn(min = 220.dp), shape = RoundedCornerShape(26.dp), containerColor = palette.menu,
		tonalElevation = 0.dp, shadowElevation = 12.dp,
	) { CompositionLocalProvider(LocalCloseMenu provides onDismiss, content = content) }
}

@Composable
fun MenuItem(title: String, symbol: ImageVector? = null, isChecked: Boolean? = null, onClick: () -> Unit) {
	val close = LocalCloseMenu.current
	val choose = {
		close()
		onClick()
	}
	Row(
		Modifier.fillMaxWidth().tappable(onClick = choose).heightIn(min = 44.dp).padding(horizontal = 18.dp, vertical = 8.dp),
		Arrangement.spacedBy(10.dp),
		Alignment.CenterVertically,
	) {
		if (isChecked != null) Box(Modifier.size(20.dp)) { if (isChecked) Symbol(Symbols.check, 20.dp) }
		if (symbol != null) Symbol(symbol, 22.dp)
		Text(title, style = Type.body)
	}
}

@Composable
fun MenuTitle(title: String) =
	Text(title, Modifier.padding(horizontal = 18.dp, vertical = 6.dp), palette.secondary, style = Type.footnote.semibold)

@Composable
fun MenuDivider() = Separator(Modifier.padding(horizontal = 18.dp, vertical = 6.dp))

@Composable
fun BarMenu(title: String, symbol: ImageVector, content: @Composable () -> Unit) {
	var isOpen by remember { mutableStateOf(false) }
	Box {
		BarButton(title, symbol) { isOpen = true }
		Menu(isOpen, { isOpen = false }, content)
	}
}

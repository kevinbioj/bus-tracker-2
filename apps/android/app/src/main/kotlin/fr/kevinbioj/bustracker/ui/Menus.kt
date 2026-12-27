package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val LocalCloseMenu = staticCompositionLocalOf<() -> Unit> { {} }

/** Menu déroulant, posé à côté de ce qui l'ouvre ; y choisir quelque chose le referme. */
@Composable
fun Menu(isOpen: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
	DropdownMenu(isOpen, onDismiss, Modifier.widthIn(min = 200.dp), shape = MaterialTheme.shapes.large) {
		CompositionLocalProvider(LocalCloseMenu provides onDismiss, content = content)
	}
}

@Composable
fun MenuItem(title: String, symbol: ImageVector? = null, isChecked: Boolean? = null, onClick: () -> Unit) {
	val close = LocalCloseMenu.current
	DropdownMenuItem(
		text = { Text(title) },
		onClick = {
			close()
			onClick()
		},
		modifier = if (isChecked == null) Modifier else Modifier.semantics { selected = isChecked },
		leadingIcon = symbol?.let { { Symbol(it, 24.dp) } },
		trailingIcon = if (isChecked == true) ({ Symbol(Symbols.check, 24.dp, scheme.primary) }) else null,
	)
}

@Composable
fun MenuTitle(title: String) =
	Text(title, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), scheme.primary, style = Type.titleSmall)

@Composable
fun MenuDivider() = HorizontalDivider(Modifier.padding(vertical = 8.dp))

@Composable
fun BarMenu(title: String, symbol: ImageVector, content: @Composable () -> Unit) {
	var isOpen by remember { mutableStateOf(false) }
	Box {
		BarButton(title, symbol) { isOpen = true }
		Menu(isOpen, { isOpen = false }, content)
	}
}

package fr.kevinbioj.bustracker.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.support.Hue
import fr.kevinbioj.bustracker.support.tick

@Composable
fun Symbol(
	symbol: ImageVector,
	size: Dp,
	tint: Color = LocalContentColor.current,
	modifier: Modifier = Modifier,
	description: String? = null,
) = Icon(symbol, description, modifier.size(size), tint)

/** Toucher sans l'onde de Material : comme sur iOS, l'élément s'estompe à peine. [ticks] : un choix, à sentir sous le doigt. */
@Composable
fun Modifier.tappable(
	description: String? = null, isEnabled: Boolean = true, ticks: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
): Modifier {
	val view = LocalView.current
	return combinedClickable(
		interactionSource = remember { MutableInteractionSource() },
		indication = PressFade,
		enabled = isEnabled,
		onClickLabel = description,
		role = Role.Button,
		onLongClick = onLongClick,
		onClick = {
			if (ticks) view.tick()
			onClick()
		},
	)
}

@Composable
fun BarButton(title: String, symbol: ImageVector, onClick: () -> Unit) {
	Box(
		Modifier.size(44.dp).tappable(onClick = onClick).semantics { contentDescription = title },
		Alignment.Center,
	) { Symbol(symbol, 24.dp) }
}

/** Interrupteur allongé d'iOS. */
@Composable
fun Toggle(isOn: Boolean, isEnabled: Boolean = true) {
	val offset by animateDpAsState(if (isOn) 22.dp else 2.dp, spring(dampingRatio = 0.8f, stiffness = 700f), label = "toggle")
	val color by animateColorAsState(if (isOn) palette.switchOn else palette.fill, label = "toggle")
	Box(
		Modifier.size(63.dp, 28.dp).alpha(if (isEnabled) 1f else 0.5f).background(color, CircleShape)
			.semantics { stateDescription = if (isOn) "Activé" else "Désactivé" },
		Alignment.CenterStart,
	) {
		Box(Modifier.offset { IntOffset(offset.roundToPx(), 0) }.size(39.dp, 24.dp).shadow(1.dp, CircleShape).background(Color.White, CircleShape))
	}
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selection: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
	BoxWithConstraints(modifier.fillMaxWidth().height(32.dp).background(palette.softFill, CircleShape).padding(2.dp)) {
		val width = maxWidth / options.size
		val offset by animateDpAsState(width * options.indexOfFirst { it.first == selection }.coerceAtLeast(0), spring(dampingRatio = 0.85f, stiffness = 600f), label = "segment")
		Box(Modifier.offset { IntOffset(offset.roundToPx(), 0) }.size(width, 28.dp).shadow(1.dp, CircleShape).background(palette.segment, CircleShape))
		Row {
			for ((value, label) in options) {
				Box(
					Modifier.width(width).height(28.dp).tappable(ticks = value != selection) { onSelect(value) },
					Alignment.Center,
				) { Text(label, style = Type.footnote.semibold) }
			}
		}
	}
}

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

@Composable
fun Badge(count: Int) = Box(
	Modifier.defaultMinSize(18.dp, 18.dp).background(Color(Hue.SYSTEM_RED), CircleShape).padding(horizontal = 5.dp),
	Alignment.Center,
) { Text("$count", color = Color.White, style = Type.caption.semibold) }

@Composable
fun PrimaryButton(title: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
	Box(
		modifier.height(48.dp).clip(CircleShape).background(Branding).tappable(onClick = onClick).padding(horizontal = 20.dp),
		Alignment.Center,
	) { Text(title, color = Color.White, style = Type.headline) }
}

@Composable
fun ActionButton(
	title: String, symbol: ImageVector, modifier: Modifier = Modifier, isOn: Boolean = false, isEnabled: Boolean = true, onClick: () -> Unit,
) {
	val color = if (isOn) Color.White else palette.accent
	Row(
		modifier.height(40.dp).alpha(if (isEnabled) 1f else 0.5f).clip(CircleShape)
			.background(if (isOn) Branding else palette.accent.copy(alpha = 0.12f))
			.tappable(isEnabled = isEnabled, ticks = true, onClick = onClick).padding(horizontal = 8.dp),
		Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
		Alignment.CenterVertically,
	) {
		Symbol(symbol, 20.dp, color)
		Text(title, color = color, style = Type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
fun Separator(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(0.5.dp).background(palette.separator))

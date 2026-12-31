package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.support.tick

@Composable
fun Symbol(
	symbol: ImageVector,
	size: Dp,
	tint: Color = LocalContentColor.current,
	modifier: Modifier = Modifier,
	description: String? = null,
) = Icon(symbol, description, modifier.size(size), tint)

/** Sans effet si [onClick] est nul. [ticks] : un choix, à sentir sous le doigt. */
@Composable
fun Modifier.tappable(
	description: String? = null,
	isEnabled: Boolean = true,
	ticks: Boolean = false,
	role: Role = Role.Button,
	onLongClick: (() -> Unit)? = null,
	onClick: (() -> Unit)?,
): Modifier {
	if (onClick == null) return this
	val view = LocalView.current
	return combinedClickable(
		interactionSource = null,
		indication = LocalIndication.current,
		enabled = isEnabled,
		onClickLabel = description,
		role = role,
		onLongClick = onLongClick,
		onClick = {
			if (ticks) view.tick()
			onClick()
		},
	)
}

@Composable
fun BarButton(title: String, symbol: ImageVector, onClick: () -> Unit) =
	IconButton(onClick) { Symbol(symbol, 24.dp, description = title) }

/** C'est la rangée où il se trouve qui se touche, et non l'interrupteur seul. */
@Composable
fun Toggle(isOn: Boolean, isEnabled: Boolean = true) = Switch(
	checked = isOn,
	onCheckedChange = null,
	modifier = Modifier.semantics { toggleableState = ToggleableState(isOn) },
	thumbContent = if (isOn) ({ Symbol(Symbols.check, SwitchDefaults.IconSize) }) else null,
	enabled = isEnabled,
)

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selection: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
	val view = LocalView.current
	Row(modifier.fillMaxWidth(), Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
		options.forEachIndexed { index, (value, label) ->
			ToggleButton(
				checked = value == selection,
				onCheckedChange = {
					if (value != selection) view.tick()
					onSelect(value)
				},
				modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
				shapes = when (index) {
					0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
					options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
					else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
				},
				// La teinte par défaut est celle de la barre où il se trouve, une fois la liste défilée.
				colors = ToggleButtonDefaults.colors(containerColor = scheme.surfaceContainerHighest),
			) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
		}
	}
}

@Composable
fun PrimaryButton(title: String, modifier: Modifier = Modifier, isEnabled: Boolean = true, onClick: () -> Unit) =
	Button(onClick, modifier.heightIn(min = 48.dp), isEnabled) { Text(title) }

@Composable
fun ActionButton(
	title: String, symbol: ImageVector, modifier: Modifier = Modifier, isOn: Boolean = false, onClick: () -> Unit,
) {
	val view = LocalView.current
	FilledTonalButton(
		onClick = {
			view.tick()
			onClick()
		},
		modifier = modifier,
		colors = if (isOn) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
		contentPadding = PaddingValues(horizontal = 12.dp),
	) {
		Symbol(symbol, 18.dp)
		Spacer(Modifier.width(8.dp))
		Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

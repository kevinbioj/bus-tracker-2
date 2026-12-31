package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val RowPadding = 16.dp
private val RowSpacing = 16.dp

@Composable
fun SectionHeader(title: String) =
	Text(title, Modifier.padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp), scheme.primary, style = Type.titleSmall)

@Composable
private fun SectionFooter(text: String) =
	Text(text, Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp), scheme.onSurfaceVariant, style = Type.bodySmall)

fun LazyListScope.section(header: String? = null, footer: String? = null, vararg rows: (@Composable () -> Unit)?) =
	section(header, footer, rows.filterNotNull(), key = null) { it() }

/**
 * Groupe de rangées détachées les unes des autres, que rapprochent leurs coins. [key] n'a qu'à distinguer celles d'un
 * même groupe : un élément peut figurer dans plusieurs.
 */
fun <T> LazyListScope.section(
	header: String? = null,
	footer: String? = null,
	items: List<T>,
	key: ((T) -> Any)?,
	row: @Composable (T) -> Unit,
) {
	if (items.isEmpty()) return
	if (header != null) item { SectionHeader(header) } else item { Spacer(Modifier.height(16.dp)) }
	items(items.size, key?.let { { index -> "$header/${it(items[index])}" } }) { index ->
		Box(
			Modifier.padding(horizontal = 16.dp).padding(bottom = if (index < items.lastIndex) ListItemDefaults.SegmentedGap else 0.dp)
				.fillMaxWidth().clip(ListItemDefaults.segmentedShapes(index, items.size).shape).background(scheme.surfaceBright),
		) { row(items[index]) }
	}
	if (footer != null) item { SectionFooter(footer) }
}

fun LazyListScope.message(text: String) = item {
	Text(text, Modifier.padding(horizontal = 16.dp, vertical = 16.dp), scheme.onSurfaceVariant, style = Type.bodyMedium)
}

@Composable
fun ListRow(
	onClick: (() -> Unit)? = null,
	onLongClick: (() -> Unit)? = null,
	minHeight: Dp = 56.dp,
	spacing: Dp = RowSpacing,
	ticks: Boolean = false,
	role: Role = Role.Button,
	content: @Composable RowScope.() -> Unit,
) {
	Row(
		Modifier.fillMaxWidth()
			.tappable(ticks = ticks, role = role, onLongClick = onLongClick, onClick = onClick)
			.defaultMinSize(minHeight = minHeight).padding(horizontal = RowPadding, vertical = 8.dp),
		Arrangement.spacedBy(spacing),
		Alignment.CenterVertically,
		content,
	)
}

@Composable
fun RowScope.RowLabel(title: String, supporting: String? = null) {
	Column(Modifier.weight(1f)) {
		Text(title, style = Type.bodyLarge)
		if (!supporting.isNullOrEmpty()) {
			Text(supporting, color = scheme.onSurfaceVariant, style = Type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

@Composable
fun Caption(text: String) =
	Text(text, color = scheme.onSurfaceVariant, style = Type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
fun RowSymbol(symbol: ImageVector, tint: Color = scheme.onSurfaceVariant) = Symbol(symbol, 24.dp, tint)

@Composable
fun CheckRow(
	isChecked: Boolean, onToggle: () -> Unit, onLongClick: (() -> Unit)? = null, minHeight: Dp = 56.dp,
	content: @Composable RowScope.() -> Unit,
) {
	ListRow(onToggle, onLongClick, minHeight, ticks = true, role = Role.Checkbox) {
		Row(
			Modifier.weight(1f).semantics { toggleableState = ToggleableState(isChecked) }, Arrangement.spacedBy(RowSpacing), Alignment.CenterVertically,
			content,
		)
		Checkbox(isChecked, onCheckedChange = null)
	}
}

@Composable
fun ToggleRow(
	title: String, isOn: Boolean, isEnabled: Boolean = true, supporting: String? = null, symbol: ImageVector? = null,
	tint: Color = scheme.onSurfaceVariant, onChange: (Boolean) -> Unit,
) {
	ListRow(onClick = if (isEnabled) ({ onChange(!isOn) }) else null, ticks = true, role = Role.Switch) {
		if (symbol != null) RowSymbol(symbol, tint)
		RowLabel(title, supporting)
		Toggle(isOn, isEnabled)
	}
}

@Composable
fun <T> PickerRow(title: String, options: List<Pair<T, String>>, selection: T, onSelect: (T) -> Unit) {
	var isOpen by remember { mutableStateOf(false) }
	Box {
		ListRow(onClick = { isOpen = true }) { RowLabel(title, options.firstOrNull { it.first == selection }?.second) }
		Menu(isOpen, { isOpen = false }) {
			for ((value, label) in options) MenuItem(label, isChecked = value == selection) { onSelect(value) }
		}
	}
}

@Composable
fun LinkRow(title: String, symbol: ImageVector? = null, value: String? = null, badge: Int = 0, onClick: () -> Unit) {
	ListRow(onClick) {
		if (symbol != null) RowSymbol(symbol)
		RowLabel(title, value)
		if (badge > 0) Badge { Text("$badge") }
	}
}

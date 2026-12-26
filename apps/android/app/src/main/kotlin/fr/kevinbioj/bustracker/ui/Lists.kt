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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val cardShape = RoundedCornerShape(26.dp)

@Composable
fun SectionHeader(title: String) =
	Text(title, Modifier.padding(start = 36.dp, end = 36.dp, top = 24.dp, bottom = 9.dp), palette.secondary, style = Type.headline)

@Composable
private fun SectionFooter(text: String) =
	Text(text, Modifier.padding(start = 36.dp, end = 36.dp, top = 7.dp), palette.secondary, style = Type.footnote)

/** Séparateur aligné sur le texte d'une rangée, après un élément de tête de cette largeur. */
fun insetAfter(leading: Dp): Dp = RowPadding + leading + RowSpacing

private val RowPadding = 20.dp
private val PlainRowPadding = 16.dp

/** Marge des rangées, que donne la liste où elles se trouvent : à l'intérieur d'un bloc, ou au bord de l'écran. */
private val LocalRowPadding = compositionLocalOf { RowPadding }
private val RowSpacing = 12.dp
private val SymbolSize = 26.dp

/** À passer pour des rangées qui commencent par un pictogramme. */
val SymbolInset = insetAfter(SymbolSize)

/** Bloc arrondi de rangées fixes, comme dans les réglages ; une rangée nulle n'y figure pas. */
fun LazyListScope.section(
	header: String? = null, footer: String? = null, separatorInset: Dp = RowPadding, vararg rows: (@Composable () -> Unit)?,
) = section(header, footer, rows.filterNotNull(), key = null, separatorInset) { it() }

/** Bloc arrondi. [key] n'a qu'à distinguer les rangées d'un même bloc : un élément peut figurer dans plusieurs. */
fun <T> LazyListScope.section(
	header: String? = null,
	footer: String? = null,
	items: List<T>,
	key: ((T) -> Any)?,
	separatorInset: Dp = RowPadding,
	row: @Composable (T) -> Unit,
) {
	if (items.isEmpty()) return
	if (header != null) item { SectionHeader(header) } else item { Spacer(Modifier.height(12.dp)) }
	items(items.size, key?.let { { index -> "$header/${it(items[index])}" } }) { index ->
		val isFirst = index == 0
		val isLast = index == items.lastIndex
		val shape = when {
			isFirst && isLast -> cardShape
			isFirst -> RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
			isLast -> RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp)
			else -> RectangleShape
		}
		// Sur une feuille vitrée, un voile plutôt qu'un fond plein.
		val color = if (LocalInSheet.current) palette.card.copy(alpha = 0.75f) else palette.card
		Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(shape).background(color)) {
			row(items[index])
			if (!isLast) Separator(Modifier.padding(start = separatorInset, end = RowPadding))
		}
	}
	if (footer != null) item { SectionFooter(footer) }
}

/** Rangées d'une liste sans blocs, chacune soulignée d'un filet. */
fun <T> LazyListScope.plainRows(items: List<T>, key: ((T) -> Any)?, row: @Composable (T) -> Unit) = items(items, key) {
	Column {
		CompositionLocalProvider(LocalRowPadding provides PlainRowPadding) { row(it) }
		PlainSeparator()
	}
}

@Composable
fun PlainSeparator(start: Dp = PlainRowPadding) = Separator(Modifier.padding(start = start, end = PlainRowPadding))

fun LazyListScope.message(text: String) = item {
	Text(text, Modifier.padding(horizontal = 16.dp, vertical = 14.dp), palette.secondary, style = Type.subheadline)
}

@Composable
fun ListRow(
	onClick: (() -> Unit)? = null,
	onLongClick: (() -> Unit)? = null,
	hasChevron: Boolean = false,
	minHeight: Dp = 52.dp,
	spacing: Dp = RowSpacing,
	ticks: Boolean = false,
	content: @Composable RowScope.() -> Unit,
) {
	Row(
		Modifier.fillMaxWidth()
			.tappable(ticks = ticks, onLongClick = onLongClick, onClick = onClick)
			.defaultMinSize(minHeight = minHeight).padding(horizontal = LocalRowPadding.current, vertical = 9.dp),
		Arrangement.spacedBy(spacing),
		Alignment.CenterVertically,
	) {
		content()
		if (hasChevron) Symbol(Symbols.next, 17.dp, palette.tertiary, Modifier.offset(x = 5.dp))
	}
}

/** Pictogramme en tête de rangée ; [SymbolInset] aligne les séparateurs sur ce qui le suit. */
@Composable
fun RowSymbol(symbol: ImageVector, tint: Color = palette.accent) = Symbol(symbol, SymbolSize, tint)

@Composable
fun ToggleRow(title: String, isOn: Boolean, isEnabled: Boolean = true, symbol: ImageVector? = null, tint: Color = palette.accent, onChange: (Boolean) -> Unit) {
	ListRow(onClick = if (isEnabled) ({ onChange(!isOn) }) else null, ticks = true) {
		if (symbol != null) RowSymbol(symbol, tint)
		Text(title, Modifier.weight(1f), style = Type.body)
		Toggle(isOn, isEnabled)
	}
}

@Composable
fun <T> PickerRow(title: String, options: List<Pair<T, String>>, selection: T, onSelect: (T) -> Unit) {
	var isOpen by remember { mutableStateOf(false) }
	ListRow(onClick = { isOpen = true }) {
		Text(title, Modifier.weight(1f), style = Type.body)
		Box {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Text(options.firstOrNull { it.first == selection }?.second.orEmpty(), color = palette.secondary, style = Type.body, maxLines = 1)
				Symbol(Symbols.choose, 18.dp, palette.secondary, Modifier.offset(x = 4.dp))
			}
			Menu(isOpen, { isOpen = false }) {
				for ((value, label) in options) MenuItem(label, isChecked = value == selection) { onSelect(value) }
			}
		}
	}
}

@Composable
fun LinkRow(title: String, symbol: ImageVector? = null, value: String? = null, badge: Int = 0, onClick: () -> Unit) {
	ListRow(onClick, hasChevron = true) {
		if (symbol != null) RowSymbol(symbol)
		Text(title, Modifier.weight(1f), style = Type.body)
		if (value != null) Text(value, color = palette.secondary, style = Type.body)
		if (badge > 0) Badge(badge)
	}
}

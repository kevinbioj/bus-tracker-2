package fr.kevinbioj.bustracker.fleet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.dayNumber
import fr.kevinbioj.bustracker.support.monthLabel
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.support.tick
import fr.kevinbioj.bustracker.support.weekday
import fr.kevinbioj.bustracker.ui.Menu
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.tappable

@Composable
fun MonthPicker(months: List<String>, selection: String?, onSelect: (String) -> Unit) {
	val index = months.indexOf(selection)
	var isOpen by remember { mutableStateOf(false) }
	Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
		Step(Symbols.previous, string(R.string.previous_month), months.getOrNull(index - 1), onSelect)
		Box {
			TextButton({ isOpen = true }) {
				Text(selection?.let(::monthLabel).orEmpty(), style = Type.titleMedium)
				Symbol(Symbols.choose, 24.dp)
			}
			Menu(isOpen, { isOpen = false }) {
				Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
					for (month in months.asReversed()) MenuItem(monthLabel(month), isChecked = month == selection) { onSelect(month) }
				}
			}
		}
		Step(Symbols.next, string(R.string.next_month), months.getOrNull(index + 1).takeIf { index >= 0 }, onSelect)
	}
}

@Composable
private fun Step(symbol: ImageVector, title: String, target: String?, onSelect: (String) -> Unit) {
	val view = LocalView.current
	IconButton(
		onClick = {
			view.tick()
			target?.let(onSelect)
		},
		enabled = target != null,
	) { Symbol(symbol, 24.dp, description = title) }
}

private val DayWidth = 48.dp

@Composable
fun DayStrip(months: List<String>, activeDays: List<String>, selection: String?, onSelect: (String) -> Unit) {
	val state = rememberLazyListState()
	val density = LocalDensity.current
	LaunchedEffect(activeDays) {
		// Au changement de mois, le premier n'est pas forcément un jour actif.
		if (activeDays.isNotEmpty() && selection !in activeDays) onSelect(activeDays.last())
	}
	Column(
		Modifier.fillMaxWidth().background(scheme.surface).padding(vertical = 6.dp),
		Arrangement.spacedBy(4.dp),
	) {
		val shownMonth = selection?.take(7)
		MonthPicker(months, shownMonth) { month -> if (month != shownMonth) onSelect("$month-01") }
		BoxWithConstraints {
			val width = constraints.maxWidth
			LaunchedEffect(activeDays, selection) {
				val index = activeDays.indexOf(selection)
				if (index >= 0) state.animateScrollToItem(index, -(width - with(density) { DayWidth.roundToPx() }) / 2)
			}
			LazyRow(state = state, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
				items(activeDays, { it }) { day ->
					val isSelected = day == selection
					val color = if (isSelected) scheme.onPrimary else scheme.onSurface
					Box(
						Modifier.size(DayWidth, 52.dp).clip(MaterialTheme.shapes.medium).background(if (isSelected) scheme.primary else scheme.surfaceContainerHigh)
							.tappable { onSelect(day) },
						Alignment.Center,
					) { DayLabel(day, weekdayColor = color, color = color) }
				}
			}
		}
	}
}

@Composable
fun DayLabel(day: String, weekdayColor: Color = scheme.onSurfaceVariant, color: Color = scheme.onSurface) =
	Column(verticalArrangement = Arrangement.spacedBy(1.dp), horizontalAlignment = Alignment.CenterHorizontally) {
		Text(weekday(day), color = weekdayColor, style = Type.labelSmall)
		Text(dayNumber(day), color = color, style = Type.titleMedium.digits)
	}

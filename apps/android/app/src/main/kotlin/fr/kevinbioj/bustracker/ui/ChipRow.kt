package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.support.tick
import kotlinx.coroutines.delay

class RowChip(val id: String, val folding: Folding, val content: @Composable (State) -> Unit) {
	enum class Folding {
		NEVER,
		WHEN_ANOTHER_EXPANDS,
		WHEN_SHORT_OF_SPACE,
	}

	class State(val isFolded: Boolean, val isMeasured: Boolean, val toggle: (() -> Unit)?)
}

fun foldingChip(
	id: String, symbol: ImageVector, label: String, tone: Tone, opticalOffset: Dp = 0.dp, open: (() -> Unit)? = null,
) = RowChip(id, RowChip.Folding.WHEN_SHORT_OF_SPACE) { state ->
	val openAndFold = {
		open?.invoke()
		state.toggle?.invoke() ?: Unit
	}
	val onClick = if (open == null || state.isFolded) state.toggle else openAndFold
	Chip(label, symbol, tone, state.isFolded, label, opticalOffset = opticalOffset, opensDetails = open != null, onClick = onClick)
}

@Composable
fun ChipRow(chips: List<RowChip>, modifier: Modifier = Modifier, trailing: RowChip? = null) {
	var expanded by remember { mutableStateOf<String?>(null) }
	val view = LocalView.current
	LaunchedEffect(expanded) {
		if (expanded == null) return@LaunchedEffect
		view.tick()
		delay(3000)
		expanded = null
	}

	val chip = @Composable { chip: RowChip, isFolded: Boolean, isMeasured: Boolean ->
		val toggle = { expanded = chip.id.takeIf { isFolded } }
		chip.content(RowChip.State(isFolded, isMeasured, toggle.takeIf { isFolded || expanded == chip.id }))
	}
	val row = @Composable { isMeasured: Boolean, isFolded: (RowChip) -> Boolean ->
		Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
			for (item in chips) key(item.id) { chip(item, isFolded(item), isMeasured) }
			if (trailing != null) {
				Spacer(Modifier.weight(1f))
				chip(trailing, isFolded(trailing), isMeasured)
			}
		}
	}
	SubcomposeLayout(modifier) { constraints ->
		fun widthOf(slot: String, content: @Composable () -> Unit) = subcompose(slot, content).single().measure(Constraints()).width

		val foldable = (chips + listOfNotNull(trailing)).filter { it.folding == RowChip.Folding.WHEN_SHORT_OF_SPACE }
		var free = constraints.maxWidth - widthOf("folded") { row(true) { it in foldable } }
		val fitting = foldable.filter { item ->
			val extra = widthOf("unfolded-${item.id}") { chip(item, false, true) } - ChipSize.roundToPx()
			(extra <= free).also { if (it) free -= extra }
		}
		val isFolded = { item: RowChip ->
			if (expanded != null) item.folding != RowChip.Folding.NEVER && item.id != expanded else item in foldable && item !in fitting
		}
		val shown = subcompose("row") { row(false, isFolded) }.single().measure(constraints.copy(minWidth = constraints.maxWidth))
		layout(shown.width, shown.height) { shown.place(0, 0) }
	}
}

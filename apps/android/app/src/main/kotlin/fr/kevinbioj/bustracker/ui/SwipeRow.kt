package fr.kevinbioj.bustracker.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

class SwipeAction(val title: String, val symbol: ImageVector, val color: Color, val onClick: () -> Unit)

private val Threshold = 88.dp

/** Rangée qui découvre une action en glissant, et la déclenche si on la lâche assez loin. */
@Composable
fun SwipeRow(leading: SwipeAction? = null, trailing: SwipeAction? = null, content: @Composable () -> Unit) {
	if (leading == null && trailing == null) {
		content()
		return
	}
	val offset = remember { Animatable(0f) }
	val scope = rememberCoroutineScope()
	val view = LocalView.current
	val density = LocalDensity.current
	val threshold = with(density) { Threshold.toPx() }
	val action = if (offset.value > 0) leading else trailing
	val isArmed = abs(offset.value) >= threshold
	val state = rememberDraggableState { delta ->
		val limit = threshold * 1.5f
		val next = (offset.value + delta).coerceIn(if (trailing == null) 0f else -limit, if (leading == null) 0f else limit)
		// Le cran se sent : au-delà, lâcher la rangée déclenche l'action.
		if (!isArmed && abs(next) >= threshold) ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.GESTURE_THRESHOLD_ACTIVATE)
		scope.launch { offset.snapTo(next) }
	}
	Box(Modifier.fillMaxWidth()) {
		if (offset.value != 0f && action != null) {
			Box(Modifier.matchParentSize()) {
				val scale by animateFloatAsState(if (isArmed) 1.2f else 0.9f, label = "swipe")
				Box(
					Modifier.align(if (offset.value > 0) Alignment.CenterStart else Alignment.CenterEnd)
						.fillMaxHeight().width(with(density) { abs(offset.value).toDp() }).padding(4.dp)
						.clip(MaterialTheme.shapes.medium).background(action.color),
					Alignment.Center,
				) { Symbol(action.symbol, 24.dp, Color.White, Modifier.scale(scale), action.title) }
			}
		}
		Box(
			Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }.draggable(
				state, Orientation.Horizontal,
				onDragStopped = {
					if (isArmed) action?.onClick?.invoke()
					offset.animateTo(0f)
				},
			),
		) { content() }
	}
}

/** Rangée à glisser, dont [content] ouvre le menu d'un appui long. */
@Composable
fun MenuRow(
	leading: SwipeAction? = null,
	trailing: SwipeAction? = null,
	menu: @Composable () -> Unit,
	content: @Composable (openMenu: () -> Unit) -> Unit,
) {
	var isOpen by remember { mutableStateOf(false) }
	SwipeRow(leading, trailing) {
		Box {
			content { isOpen = true }
			Menu(isOpen, { isOpen = false }, menu)
		}
	}
}

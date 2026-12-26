package fr.kevinbioj.bustracker.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

class SwipeAction(val title: String, val symbol: ImageVector, val color: Color, val onClick: () -> Unit)

/** Rangée qui découvre une action en glissant ; la glisser jusqu'au bout la déclenche. */
@Composable
fun SwipeRow(leading: SwipeAction? = null, trailing: SwipeAction? = null, content: @Composable () -> Unit) {
	if (leading == null && trailing == null) {
		content()
		return
	}
	val offset = remember { Animatable(0f) }
	val scope = rememberCoroutineScope()
	val view = LocalView.current
	val reveal = with(LocalDensity.current) { 78.dp.toPx() }
	val state = rememberDraggableState { delta ->
		val next = (offset.value + delta).coerceIn(if (trailing == null) 0f else -10_000f, if (leading == null) 0f else 10_000f)
		scope.launch { offset.snapTo(next) }
	}
	fun trigger(action: SwipeAction) {
		ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.CONFIRM)
		scope.launch { offset.animateTo(0f) }
		action.onClick()
	}
	Box(Modifier.fillMaxWidth()) {
		val action = if (offset.value > 0) leading else trailing
		if (offset.value != 0f && action != null) {
			Column(
				Modifier.align(if (offset.value > 0) Alignment.CenterStart else Alignment.CenterEnd)
					.width(with(LocalDensity.current) { abs(offset.value).toDp() })
					.padding(horizontal = 6.dp).height(48.dp)
					.clip(CircleShape).background(action.color).clickable { trigger(action) },
				Arrangement.Center,
				Alignment.CenterHorizontally,
			) {
				Symbol(action.symbol, 20.dp, Color.White)
				Text(action.title, color = Color.White, style = Type.caption2.semibold, maxLines = 1, overflow = TextOverflow.Clip)
			}
		}
		Box(
			Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }.draggable(
				state, Orientation.Horizontal,
				onDragStopped = { velocity ->
					val width = view.width * 0.55f
					if (action != null && abs(offset.value) > width) {
						trigger(action)
					} else {
						val isRevealed = abs(offset.value + velocity * 0.1f) > reveal / 2 && offset.value != 0f
						offset.animateTo(if (!isRevealed) 0f else if (offset.value > 0) reveal else -reveal)
					}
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

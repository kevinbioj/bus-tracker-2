package fr.kevinbioj.bustracker.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** Faux pour un écran recouvert par un autre, ou d'un onglet masqué : il garde son état, mais ne charge plus rien. */
val LocalIsActive = compositionLocalOf { true }

/** Retour à l'écran précédent ; nul à la racine. */
val LocalBack = compositionLocalOf<(() -> Unit)?> { null }

@Composable
fun ActiveEffect(vararg keys: Any?, block: suspend () -> Unit) {
	val isActive = LocalIsActive.current
	LaunchedEffect(isActive, *keys) { if (isActive) block() }
}

/** Chemin que parcourt un écran qui entre ou sort. */
private val Shift = 32.dp

/** Part de la transition où l'écran quitté s'efface ; l'autre apparaît ensuite. */
private const val HANDOVER = 0.3f

/** Pile d'écrans, racine comprise : le nouveau relaie le précédent dans un léger glissement, et le garde vivant derrière lui. */
@Composable
fun <T> StackHost(path: List<T>, onBack: () -> Unit, content: @Composable (T) -> Unit) {
	val shown = remember { mutableStateListOf<T>().also { it.addAll(path) } }
	val progress = remember { Animatable(1f) }
	val shift = with(LocalDensity.current) { Shift.toPx() }
	val scope = rememberCoroutineScope()
	val currentOnBack by rememberUpdatedState(onBack)
	val isActive = LocalIsActive.current

	val focus = LocalFocusManager.current
	// Le geste de retour laisse entrevoir l'écran précédent tant que le doigt n'est pas levé.
	PredictiveBackHandler(isActive && path.size > 1) { gesture ->
		try {
			gesture.collect { progress.snapTo(1 - 0.5f * it.progress) }
			currentOnBack()
		} catch (cancellation: CancellationException) {
			scope.launch { progress.animateTo(1f) }
			throw cancellation
		}
	}

	LaunchedEffect(path) {
		val current = shown.toList()
		if (current != path) focus.clearFocus()
		val motion = tween<Float>(300, easing = FastOutSlowInEasing)
		when {
			current == path -> progress.animateTo(1f, motion)
			path.size > current.size && path.subList(0, current.size) == current -> {
				progress.snapTo(0f)
				shown.addAll(path.drop(current.size))
				progress.animateTo(1f, motion)
			}
			path.isNotEmpty() && path.size < current.size && current.subList(0, path.size) == path -> {
				val removed = current.size - 1 - path.size
				repeat(removed) { shown.removeAt(path.size) }
				progress.animateTo(0f, motion)
				shown.removeAt(shown.lastIndex)
				progress.snapTo(1f)
			}
			else -> {
				shown.clear()
				shown.addAll(path)
				progress.snapTo(1f)
			}
		}
	}

	Box(Modifier.fillMaxSize()) {
		shown.forEachIndexed { index, route ->
			key(index, route) {
				val isTop = index == shown.lastIndex
				val isVisible = isTop || index == shown.lastIndex - 1 && progress.value < 1f
				Box(
					Modifier.fillMaxSize()
						.graphicsLayer {
							if (isTop && shown.size > 1) {
								translationX = (1 - progress.value) * shift
								alpha = ((progress.value - HANDOVER) / (1 - HANDOVER)).coerceIn(0f, 1f)
							} else if (index == shown.lastIndex - 1) {
								translationX = -progress.value * shift
								alpha = (1 - progress.value / HANDOVER).coerceIn(0f, 1f)
							}
						}
						.drawWithContent { if (isVisible) drawContent() }
						.pointerInput(Unit) { detectTapGestures { } },
				) {
					CompositionLocalProvider(
						LocalIsActive provides (isActive && isTop),
						LocalBack provides if (index > 0) onBack else null,
					) { content(route) }
				}
			}
		}
	}
}

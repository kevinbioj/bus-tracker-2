package fr.kevinbioj.bustracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager

/** Faux pour un écran recouvert par un autre, ou d'un onglet masqué : il garde son état, mais ne charge plus rien. */
val LocalIsActive = compositionLocalOf { true }

/** Retour à l'écran précédent ; nul à la racine. */
val LocalBack = compositionLocalOf<(() -> Unit)?> { null }

/** Tâche suspendue tant que l'écran est recouvert, relancée quand il revient. */
@Composable
fun ActiveEffect(vararg keys: Any?, block: suspend () -> Unit) {
	val isActive = LocalIsActive.current
	LaunchedEffect(isActive, *keys) { if (isActive) block() }
}

/** Pile d'écrans, racine comprise : le nouveau glisse depuis la droite, le précédent reste vivant derrière lui. */
@Composable
fun <T> StackHost(path: List<T>, onBack: () -> Unit, content: @Composable (T) -> Unit) {
	val shown = remember { mutableStateListOf<T>().also { it.addAll(path) } }
	val progress = remember { Animatable(1f) }
	val isTransparent = LocalInSheet.current
	val isActive = LocalIsActive.current

	val focus = LocalFocusManager.current
	BackHandler(isActive && path.size > 1, onBack)

	LaunchedEffect(path) {
		val current = shown.toList()
		if (current != path) focus.clearFocus()
		val motion = spring<Float>(dampingRatio = 1f, stiffness = 420f, visibilityThreshold = 0.001f)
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
							translationX = when {
								isTop && shown.size > 1 -> (1 - progress.value) * size.width
								// Dans une feuille vitrée, deux écrans superposés se liraient l'un à travers l'autre.
								index == shown.lastIndex - 1 -> -progress.value * size.width * if (isTransparent) 1f else 0.3f
								else -> 0f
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

package fr.kevinbioj.bustracker.journeys

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.spring
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import kotlin.math.abs
import kotlinx.coroutines.flow.drop

/**
 * Accroche la liste à sa rangée [index], le prochain arrêt : elle avance alors avec le véhicule, jusqu'à ce qu'on la tire.
 * Suivre le véhicule l'y ramène. Le défilement rendu est à donner à la liste.
 */
@Composable
fun rememberCallsHook(index: Int, list: LazyListState, isFollowing: Boolean): FlingBehavior {
	val density = LocalDensity.current
	val view = LocalView.current
	val default = ScrollableDefaults.flingBehavior()
	val hook = remember(list, density, default) { CallsHook(list, density, default, index) }
	SideEffect { hook.index = index }

	LaunchedEffect(hook) {
		list.interactionSource.interactions.collect { if (it is DragInteraction.Start) hook.isHooked = false }
	}
	LaunchedEffect(hook) {
		snapshotFlow { list.isScrollInProgress }.drop(1).collect { if (!it && !hook.isHooked) hook.isHooked = hook.isInPlace }
	}
	// Le cran se sent quand le doigt, ou l'élan qu'il a donné, amène le prochain arrêt à sa place.
	LaunchedEffect(hook) {
		snapshotFlow { hook.isInPlace }.drop(1).collect {
			if (it && !hook.isHooked) ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.GESTURE_THRESHOLD_ACTIVATE)
		}
	}
	// La feuille change de hauteur, en s'ouvrant comme quand on la tire.
	LaunchedEffect(hook) {
		snapshotFlow { list.layoutInfo.viewportSize.height }.collect {
			if (hook.isHooked && !list.isScrollInProgress) list.requestScrollToItem(hook.index)
		}
	}
	LaunchedEffect(hook, index) { if (hook.isHooked && !list.isScrollInProgress) list.animateScrollToItem(index) }
	LaunchedEffect(hook, isFollowing) {
		if (!isFollowing) return@LaunchedEffect
		hook.isHooked = true
		list.animateScrollToItem(hook.index)
	}
	return hook
}

private class CallsHook(
	private val list: LazyListState,
	private val density: Density,
	private val default: FlingBehavior,
	index: Int,
) : FlingBehavior {
	var index by mutableIntStateOf(index)
	var isHooked by mutableStateOf(true)

	/** Ce qu'il reste à défiler, en pixels ; estimé tant que la rangée n'est pas à l'écran. */
	private val distance: Float
		get() {
			val rows = list.layoutInfo.visibleItemsInfo
			val first = rows.firstOrNull() ?: return 0f
			val offset = rows.firstOrNull { it.index == index }?.offset?.toFloat()
				?: (first.offset + (index - first.index) * rows.map { it.size }.average().toFloat())
			// Près du terminus, le prochain arrêt ne peut pas monter jusqu'en haut.
			val last = rows.last().takeIf { it.index == list.layoutInfo.totalItemsCount - 1 } ?: return offset
			val remaining = last.offset + last.size + list.layoutInfo.afterContentPadding - list.layoutInfo.viewportEndOffset
			return offset.coerceAtMost(remaining.toFloat())
		}

	val isInPlace: Boolean get() = abs(distance) < with(density) { 4.dp.toPx() }

	/**
	 * Un défilement s'accroche s'il allait finir tout près, ou si son élan dépassait la rangée de peu. Un franc lancer passe
	 * outre, et l'on s'en éloigne librement.
	 */
	override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
		val distance = distance
		val overshoot = splineBasedDecay<Float>(density).calculateTargetValue(0f, initialVelocity) - distance
		val reach = with(density) { (if (distance * overshoot > 0) 240.dp else 40.dp).toPx() }
		if (abs(overshoot) >= reach) return with(default) { performFling(initialVelocity) }

		var done = 0f
		animate(0f, distance, initialVelocity, spring(stiffness = Spring.StiffnessMediumLow)) { value, _ -> done += scrollBy(value - done) }
		return 0f
	}
}

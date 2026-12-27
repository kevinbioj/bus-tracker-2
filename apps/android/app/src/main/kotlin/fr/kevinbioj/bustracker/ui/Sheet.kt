package fr.kevinbioj.bustracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class Detent { COMPACT, MEDIUM, LARGE }

private val CompactHeight = 256.dp

class SheetState(internal val detents: List<Detent>) {
	var detent by mutableStateOf(detents.first())
	internal var heights by mutableStateOf(emptyMap<Detent, Dp>())

	/** Nulle tant que l'écran n'a pas été mesuré. */
	fun heightOf(detent: Detent): Dp = heights[detent] ?: 0.dp
}

/** Feuille où se trouve un écran. [handleHeight] : place à laisser à la poignée, posée par-dessus son contenu. */
class SheetSurface(val color: Color, val handleHeight: Dp)

/** Nul hors d'une feuille. */
val LocalSheet = compositionLocalOf<SheetSurface?> { null }

/** Referme la feuille où l'on se trouve ; nul ailleurs. */
val LocalDismiss = compositionLocalOf<(() -> Unit)?> { null }

/** Position de la feuille pendant qu'on la tire ou qu'elle rejoint un arrêt. Tout s'y mesure en pixels. */
private class SheetMotion(
	private val scope: CoroutineScope,
	private val state: SheetState,
	private val heights: Map<Detent, Float>,
	private val visible: Animatable<Float, *>,
	/** Une feuille qui redescend ne se rattrape plus. */
	private val isHeld: () -> Boolean,
	private val onDismiss: () -> Unit,
) : NestedScrollConnection {
	val largest = heights.values.max()
	val smallest = heights.values.min()
	private val medium = heights[Detent.MEDIUM] ?: smallest
	val height: Float get() = visible.value

	/** 0 tant que la feuille flotte, 1 quand elle occupe tout. */
	val fullness: Float
		get() = if (largest <= medium) 1f else ((height - medium) / (largest - medium)).coerceIn(0f, 1f)

	suspend fun settleAt(detent: Detent, velocity: Float = 0f) {
		visible.animateTo(heights[detent] ?: smallest, spring(dampingRatio = 0.88f, stiffness = 380f), velocity)
	}

	suspend fun hide() {
		visible.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 1f))
	}

	fun drag(delta: Float) {
		if (!isHeld()) return
		val next = (height - delta).coerceIn(0f, largest)
		scope.launch { visible.snapTo(next) }
	}

	fun release(velocity: Float) {
		if (!isHeld()) return
		val projected = height - velocity * 0.18f
		if (projected < smallest * 0.6f) return onDismiss()
		val nearest = heights.minBy { abs(it.value - projected) }.key
		state.detent = nearest
		scope.launch { settleAt(nearest, -velocity) }
	}

	// La liste ne défile qu'une fois la feuille en grand ; revenue en haut, elle rend la main à la feuille.
	override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
		if (source != NestedScrollSource.UserInput || available.y >= 0 || height >= largest) return Offset.Zero
		val used = max(available.y, height - largest)
		drag(used)
		return Offset(0f, used)
	}

	override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
		if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
		drag(available.y)
		return Offset(0f, available.y)
	}

	override suspend fun onPreFling(available: Velocity): Velocity {
		// Amenée à un arrêt par le doigt seul, elle n'a plus qu'à s'en souvenir.
		heights.entries.firstOrNull { abs(it.value - height) < 1f }?.let {
			if (isHeld()) state.detent = it.key
			return Velocity.Zero
		}
		release(available.y)
		return available
	}
}

/**
 * Feuille de la carte, présentée tant que [item] n'est pas nul ; elle garde le dernier à l'écran le temps de
 * redescendre. On se sert de ce qui est derrière tant qu'elle n'est pas en grand. Celle de Material ne connaît que deux
 * hauteurs : la troisième laisse la carte entière à qui suit un véhicule.
 */
@Composable
fun <T : Any> Sheet(item: T?, state: SheetState, onDismiss: () -> Unit, content: @Composable (T) -> Unit) {
	val density = LocalDensity.current
	val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
	val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
	val scope = rememberCoroutineScope()
	val visible = remember { Animatable(0f) }
	val currentOnDismiss by rememberUpdatedState(onDismiss)
	val isPresented by rememberUpdatedState(item != null)
	var lastItem by remember { mutableStateOf(item) }

	BoxWithConstraints(Modifier.fillMaxSize()) {
		val heights = state.detents.associateWith {
			when (it) {
				Detent.COMPACT -> CompactHeight + navigationBar
				Detent.MEDIUM -> maxHeight * 0.525f
				Detent.LARGE -> maxHeight - statusBar - 8.dp
			}
		}
		SideEffect {
			state.heights = heights
			if (item != null) lastItem = item
		}
		val motion = remember(heights) {
			SheetMotion(scope, state, with(density) { heights.mapValues { it.value.toPx() } }, visible, { isPresented }) { currentOnDismiss() }
		}
		LaunchedEffect(isPresented, state.detent, motion) {
			if (isPresented) {
				motion.settleAt(state.detent)
			} else if (lastItem != null) {
				motion.hide()
				lastItem = null
			}
		}

		val shown = item ?: lastItem ?: return@BoxWithConstraints
		val scrim = scheme.scrim
		val blocksBehind = isPresented && state.detent == Detent.LARGE
		Box(
			Modifier.fillMaxSize()
				.drawBehind { drawRect(scrim, alpha = 0.32f * motion.fullness) }
				.then(
					if (!blocksBehind) Modifier
					else Modifier.pointerInput(Unit) { detectTapGestures { state.detent = Detent.MEDIUM } },
				),
		)
		BackHandler(isPresented, currentOnDismiss)
		Panel(motion) { CompositionLocalProvider(LocalDismiss provides currentOnDismiss) { content(shown) } }
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxWithConstraintsScope.Panel(motion: SheetMotion, content: @Composable () -> Unit) {
	val color = BottomSheetDefaults.ContainerColor
	Surface(
		Modifier.align(Alignment.BottomCenter)
			.layout { measurable, constraints ->
				val height = max(motion.height, motion.smallest).roundToInt()
				val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, height))
				layout(constraints.maxWidth, height) {
					placeable.place(0, (motion.smallest - motion.height).coerceAtLeast(0f).roundToInt())
				}
			}
			.nestedScroll(motion)
			.draggable(rememberDraggableState(motion::drag), Orientation.Vertical, onDragStopped = { motion.release(it) }),
		shape = BottomSheetDefaults.ExpandedShape,
		color = color,
		shadowElevation = 6.dp,
	) {
		CompositionLocalProvider(LocalSheet provides remember(color) { SheetSurface(color, handleHeight = 20.dp) }, content = content)
		// Un gris moyen se voit aussi bien sur un fond clair que sur un fronton noir.
		Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
			Box(Modifier.padding(top = 8.dp).size(32.dp, 4.dp).background(Color(0xB3808080), CircleShape))
		}
	}
}

/**
 * Feuille modale, qui redescend avant de disparaître quand [isPresented] devient faux. [isTall] : elle s'ouvre
 * d'emblée en grand.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModalSheet(isPresented: Boolean, onDismiss: () -> Unit, isTall: Boolean = false, content: @Composable () -> Unit) {
	var isShown by remember { mutableStateOf(false) }
	if (!isPresented && !isShown) return
	val state = rememberModalBottomSheetState(skipPartiallyExpanded = isTall)
	LaunchedEffect(isPresented) {
		if (isPresented) {
			isShown = true
		} else {
			state.hide()
			isShown = false
		}
	}
	val color = scheme.surfaceContainer
	ModalBottomSheet(
		onDismiss, Modifier.statusBarsPadding(), state, containerColor = color,
		// Le contenu passe sous la barre de navigation : chaque écran en tient compte.
		contentWindowInsets = { WindowInsets(0) },
	) {
		CompositionLocalProvider(
			LocalSheet provides remember(color) { SheetSurface(color, handleHeight = 0.dp) },
			LocalDismiss provides onDismiss,
			LocalBack provides null,
			LocalBottomBarHeight provides 0.dp,
			content = content,
		)
	}
}

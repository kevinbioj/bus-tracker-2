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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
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

/** Hauteurs d'arrêt, de la plus basse à la plus haute. */
enum class Detent { COMPACT, MEDIUM, LARGE }

private val Margin = 8.dp
private val CompactHeight = 250.dp

/** Hauteur courante d'une feuille, et place qu'elle prend à chacun de ses arrêts. */
class SheetState(internal val detents: List<Detent>) {
	var detent by mutableStateOf(detents.first())
	internal var heights by mutableStateOf(emptyMap<Detent, Dp>())

	/** Marge comprise ; nulle tant que l'écran n'a pas été mesuré. */
	fun heightOf(detent: Detent): Dp = heights[detent] ?: 0.dp
}

/** Vrai dans une feuille : la barre s'y passe de la marge d'état, et le fond est celui de la feuille. */
val LocalInSheet = compositionLocalOf { false }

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

	/** Part de la hauteur de travail déjà atteinte. */
	val presence: Float get() = (height / medium).coerceIn(0f, 1f)

	/** Part du chemin faite entre l'arrêt [detent] et le suivant ; 1 si la feuille ne s'y arrête pas. */
	fun progressBeyond(detent: Detent): Float {
		val start = heights[detent] ?: return 1f
		val end = heights.values.filter { it > start }.minOrNull() ?: return 0f
		return ((height - start) / (end - start)).coerceIn(0f, 1f)
	}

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
		if (heights.values.any { abs(it - height) < 1f }) return Velocity.Zero
		release(available.y)
		return available
	}
}

/**
 * Feuille présentée tant que [item] n'est pas nul ; elle garde le dernier à l'écran le temps de redescendre. Repliée
 * ou à mi-hauteur, c'est une carte vitrée posée à distance des bords ; en grand, elle touche les côtés et le bas.
 *
 * [isModal] : ce qui est derrière est voilé, et le toucher la referme. Sinon, on peut s'en servir tant que la
 * feuille n'est pas en grand, et elle devient opaque dès qu'elle quitte son arrêt le plus bas.
 */
@Composable
fun <T : Any> Sheet(
	item: T?,
	state: SheetState,
	isModal: Boolean,
	backdrop: Backdrop,
	onDismiss: () -> Unit,
	onHidden: () -> Unit = {},
	content: @Composable (T) -> Unit,
) {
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
				Detent.COMPACT -> CompactHeight + Margin + navigationBar / 2
				Detent.MEDIUM -> maxHeight * 0.525f
				Detent.LARGE -> maxHeight - statusBar - Margin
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
				onHidden()
			}
		}

		val shown = item ?: lastItem ?: return@BoxWithConstraints
		val blocksBehind = isPresented && (isModal || state.detent == Detent.LARGE)
		Box(
			Modifier.fillMaxSize()
				.drawBehind { drawRect(Color.Black, alpha = 0.2f * if (isModal) motion.presence else motion.fullness) }
				.then(
					if (!blocksBehind) Modifier
					else Modifier.pointerInput(isModal) {
						detectTapGestures { if (isModal) currentOnDismiss() else state.detent = Detent.MEDIUM }
					},
				),
		)
		BackHandler(isPresented, currentOnDismiss)
		ElevatedTheme { Panel(motion, isModal, backdrop) { CompositionLocalProvider(LocalDismiss provides currentOnDismiss) { content(shown) } } }
	}
}

@Composable
private fun BoxWithConstraintsScope.Panel(motion: SheetMotion, isModal: Boolean, backdrop: Backdrop, content: @Composable () -> Unit) {
	val bottomRadius = 36.dp * (1 - motion.fullness)
	val shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp, bottomStart = bottomRadius, bottomEnd = bottomRadius)
	// Les blocs blancs d'une feuille modale se détachent d'un fond gris, qui se devine déjà à travers le verre.
	val color = if (isModal) palette.grouped else palette.background
	val veil = if (isModal) 0.4f else 0f
	Box(
		Modifier.align(Alignment.BottomCenter)
			.layout { measurable, constraints ->
				val inset = (Margin.toPx() * (1 - motion.fullness)).roundToInt()
				val height = (max(motion.height, motion.smallest) - inset).roundToInt().coerceAtLeast(0)
				val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth - 2 * inset, height))
				layout(constraints.maxWidth, placeable.height + inset) {
					placeable.place(inset, (motion.smallest - motion.height).coerceAtLeast(0f).roundToInt())
				}
			}
			.glass(shape, backdrop, blur = 24.dp, elevation = 12.dp)
			.drawBehind { drawRect(color, alpha = veil + (1 - veil) * motion.progressBeyond(if (isModal) Detent.MEDIUM else Detent.COMPACT)) }
			.nestedScroll(motion)
			.draggable(rememberDraggableState(motion::drag), Orientation.Vertical, onDragStopped = { motion.release(it) })
			// Rien de ce qui touche la feuille ne doit atteindre ce qu'elle recouvre.
			.pointerInput(Unit) { detectTapGestures { } },
	) {
		CompositionLocalProvider(LocalInSheet provides true, content = content)
		// Un gris moyen se voit aussi bien sur un fond clair que sur un fronton noir.
		Box(Modifier.align(Alignment.TopCenter).padding(top = 6.dp).size(57.dp, 4.dp).background(Color(0x80808080), CircleShape))
	}
}

/** Feuilles modales demandées par les écrans, dessinées au-dessus de tout par [SheetHost]. */
class SheetRegistry {
	internal class Entry(detents: List<Detent>, val onDismiss: () -> Unit, val content: @Composable () -> Unit) {
		val state = SheetState(detents)
		var isPresented by mutableStateOf(true)
	}

	internal val entries = mutableStateListOf<Entry>()
}

val LocalSheetRegistry = compositionLocalOf<SheetRegistry> { error("Aucun hôte de feuilles") }

/** Présente une feuille modale tant que cet appel est composé. */
@Composable
fun ModalSheet(onDismiss: () -> Unit, detents: List<Detent> = listOf(Detent.MEDIUM, Detent.LARGE), content: @Composable () -> Unit) {
	val registry = LocalSheetRegistry.current
	val currentContent by rememberUpdatedState(content)
	val currentOnDismiss by rememberUpdatedState(onDismiss)
	DisposableEffect(registry) {
		val entry = SheetRegistry.Entry(detents, { currentOnDismiss() }) { currentContent() }
		registry.entries += entry
		onDispose { entry.isPresented = false }
	}
}

@Composable
fun SheetHost(registry: SheetRegistry, backdrop: Backdrop) {
	for (entry in registry.entries) {
		key(entry) {
			Sheet(
				item = entry.takeIf { it.isPresented }, entry.state, isModal = true, backdrop,
				onDismiss = entry.onDismiss, onHidden = { registry.entries -= entry },
			) { it.content() }
		}
	}
}

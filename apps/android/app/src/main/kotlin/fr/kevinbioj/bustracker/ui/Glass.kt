package fr.kevinbioj.bustracker.ui

import android.os.Build
import android.view.ViewTreeObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.pow

/** Avant Android 12, le système ignore le flou : ce que le verre recouvre resterait net sous les textes. */
private val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * Compte les images dessinées par la fenêtre. Android garde en cache le rendu d'un calque flou sans voir que son
 * contenu a changé : le verre lit ce compteur pour se redessiner à la suite de ce qu'il recouvre.
 */
class FrameTicker : ViewTreeObserver.OnPreDrawListener {
	var frames by mutableIntStateOf(0)
		private set
	private var isOwnFrame = false

	override fun onPreDraw(): Boolean {
		// Compter provoque une image de plus : ne pas la compter elle-même laisse l'écran se reposer.
		isOwnFrame = !isOwnFrame
		if (isOwnFrame) frames++
		return true
	}
}

val LocalFrameTicker = staticCompositionLocalOf<FrameTicker> { error("Aucune fenêtre suivie") }

@Composable
fun rememberFrameTicker(): FrameTicker {
	val view = LocalView.current
	val ticker = remember { FrameTicker() }
	DisposableEffect(view) {
		view.viewTreeObserver.addOnPreDrawListener(ticker)
		onDispose { view.viewTreeObserver.removeOnPreDrawListener(ticker) }
	}
	return ticker
}

/**
 * Ce qui se trouve derrière une surface vitrée : le contenu est enregistré en se dessinant, puis redessiné flou
 * sous le verre.
 */
class Backdrop(val layer: GraphicsLayer, internal val ticker: FrameTicker) {
	internal var coordinates: LayoutCoordinates? = null
	internal val position: Offset get() = coordinates.window
}

private val LayoutCoordinates?.window: Offset
	get() = this?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero

val LocalBackdrop = compositionLocalOf<Backdrop?> { null }

@Composable
fun rememberBackdrop(): Backdrop {
	val layer = rememberGraphicsLayer()
	val ticker = LocalFrameTicker.current
	return remember(layer, ticker) { Backdrop(layer, ticker) }
}

fun Modifier.backdropSource(backdrop: Backdrop): Modifier = if (!canBlur) this else this
	.onGloballyPositioned { backdrop.coordinates = it }
	.drawWithContent {
		backdrop.layer.record { this@drawWithContent.drawContent() }
		drawLayer(backdrop.layer)
	}

/** Sans flou possible, la teinte s'épaissit pour masquer ce qu'elle recouvre. */
@Composable
fun Modifier.blurred(backdrop: Backdrop, radius: Dp, tint: Color): Modifier {
	if (!canBlur) return background(tint.copy(alpha = 1 - (1 - tint.alpha).pow(3)))
	val layer = rememberGraphicsLayer()
	val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
	return this
		.onGloballyPositioned { holder[0] = it }
		.drawBehind {
			backdrop.ticker.frames
			layer.renderEffect = BlurEffect(radius.toPx(), radius.toPx(), TileMode.Clamp)
			val shift = backdrop.position - holder[0].window
			layer.record { translate(shift.x, shift.y) { drawLayer(backdrop.layer) } }
			clipRect {
				drawLayer(layer)
				drawRect(tint)
			}
		}
}

@Composable
fun Modifier.glass(
	shape: Shape = CircleShape,
	backdrop: Backdrop? = LocalBackdrop.current,
	blur: Dp = 14.dp,
	elevation: Dp = 6.dp,
): Modifier {
	val shadowed = shadow(elevation, shape, clip = false, ambientColor = Color(0x40000000), spotColor = Color(0x40000000))
		.clip(shape)
	val surface = when {
		backdrop == null -> shadowed.background(palette.solidGlass)
		canBlur -> shadowed.blurred(backdrop, blur, palette.glass)
		else -> shadowed.background(palette.solidGlass.copy(alpha = 1f))
	}
	return surface.border(0.5.dp, palette.glassEdge, shape)
}

/** Bandeau flou qui s'efface vers le bas, sous la barre d'état ou de navigation. */
@Composable
fun Modifier.blurFade(backdrop: Backdrop, tint: Color, solid: Float = 0.6f): Modifier = this
	.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
	.drawWithContent {
		drawContent()
		drawRect(Brush.verticalGradient(solid to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
	}
	.blurred(backdrop, 12.dp, tint)

fun Modifier.fadeTop(height: () -> Float): Modifier = this
	.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
	.drawWithContent {
		drawContent()
		val end = height()
		if (end > 0) {
			drawRect(
				Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = end),
				blendMode = BlendMode.DstIn,
			)
		}
	}

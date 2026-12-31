package fr.kevinbioj.bustracker.catalog

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.support.LineColors
import fr.kevinbioj.bustracker.ui.Caption
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.rememberRemoteImage
import fr.kevinbioj.bustracker.ui.semibold

/** Sur un fond déjà à la couleur de la ligne, le liseré encadrerait le numéro au lieu de détacher la pastille. */
val LocalIsOnLineColor = staticCompositionLocalOf { false }

/** Mêmes proportions que sur la carte du site (`line-badges.ts`) : 19 de haut, liseré compris, pour un texte de 13. */
class PillMetrics(height: Float) {
	private val unit = height / 19
	val outline = unit * 0.5f
	val radius = unit * 3
	val fontSize = unit * 13
	val padding = unit * 3.5f
	val textInset = (padding + outline) * 2
	val minimumWidth = unit * 24 + outline * 2

	companion object {
		const val MINIMUM_TEXT_SCALE = 0.5f
	}
}

@Composable
fun LineBadge(line: Line?, height: Dp, maxWidth: Dp = 88.dp) {
	val image = line?.cartridgeHref?.let { rememberRemoteImage(it).value }
	if (image != null) {
		Image(
			image, line.label,
			Modifier.height(height).widthIn(max = maxWidth), Alignment.CenterStart, ContentScale.Fit,
		)
		return
	}
	val colors = line?.colors ?: LineColors()
	val metrics = PillMetrics(height.value)
	val outline = if (LocalIsOnLineColor.current) Color(colors.background) else Color.White
	Box(
		Modifier.height(height).widthIn(min = metrics.minimumWidth.dp, max = maxWidth)
			.background(outline, RoundedCornerShape((metrics.radius + metrics.outline).dp)).padding(metrics.outline.dp)
			.background(Color(colors.background), RoundedCornerShape(metrics.radius.dp)).padding(horizontal = metrics.padding.dp),
		Alignment.Center,
	) {
		val text = line?.shortNumber ?: "?"
		val style = fittedText(text, metrics, maxWidth).style
		Text(text, color = Color(colors.foreground), maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
	}
}

@Composable
fun lineBadgeWidth(line: Line, height: Dp, maxWidth: Dp): Dp {
	val image = line.cartridgeHref?.let { rememberRemoteImage(it).value }
	if (image != null) return image.widthAt(height).coerceAtMost(maxWidth)
	val metrics = PillMetrics(height.value)
	return (fittedText(line.shortNumber, metrics, maxWidth).width + metrics.reservedInset).coerceIn(metrics.minimumWidth.dp, maxWidth)
}

fun ImageBitmap.widthAt(height: Dp): Dp = height * (width.toFloat() / this.height)

/** Un point de plus : arrondie par défaut, la place couperait le texte. */
private val PillMetrics.reservedInset: Dp get() = textInset.dp + 1.dp

private class FittedText(val style: TextStyle, val width: Dp)

/** Le texte suit la hauteur du cartouche, pas la taille de police du téléphone. */
@Composable
private fun fittedText(text: String, metrics: PillMetrics, maxWidth: Dp): FittedText {
	val measurer = rememberTextMeasurer()
	val density = LocalDensity.current
	return remember(text, metrics.fontSize, maxWidth, measurer, density) {
		with(density) {
			fun style(scale: Float) =
				Type.bodyLarge.bold.copy(fontSize = (metrics.fontSize * scale).dp.toSp(), lineHeight = TextUnit.Unspecified)
			fun width(style: TextStyle) = measurer.measure(text, style, maxLines = 1).size.width.toDp()
			val scale = ((maxWidth - metrics.reservedInset) / width(style(1f))).coerceIn(PillMetrics.MINIMUM_TEXT_SCALE, 1f)
			val fitted = style(scale)
			FittedText(fitted, width(fitted))
		}
	}
}

val LineLabelBadgeWidth = 56.dp

@Composable
fun RowScope.LineLabel(line: Line, subtitle: String? = null) {
	Box(Modifier.widthIn(min = LineLabelBadgeWidth)) { LineBadge(line, 30.dp) }
	Column(Modifier.weight(1f)) {
		Text(line.label, style = Type.bodyMedium.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
		if (subtitle != null) Caption(subtitle)
	}
}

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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.kevinbioj.bustracker.support.LineColors
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.rememberRemoteImage
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.semibold

private val Padding = 6.dp

private fun minimumWidth(height: Dp) = height * 1.15f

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
	Box(
		Modifier.height(height).widthIn(min = minimumWidth(height), max = maxWidth)
			.background(Color(colors.background), RoundedCornerShape(6.dp)).padding(horizontal = Padding),
		Alignment.Center,
	) {
		val text = line?.shortNumber ?: "?"
		Text(text, color = Color(colors.foreground), maxLines = 1, overflow = TextOverflow.Ellipsis, style = textStyle(text, height))
	}
}

/** Place que prendra [LineBadge], pour qui doit la réserver d'avance. */
@Composable
fun lineBadgeWidth(line: Line, height: Dp, maxWidth: Dp): Dp {
	val image = line.cartridgeHref?.let { rememberRemoteImage(it).value }
	if (image != null) return image.widthAt(height).coerceAtMost(maxWidth)
	val text = rememberTextMeasurer().measure(line.shortNumber, textStyle(line.shortNumber, height), maxLines = 1)
	// Un point de plus : arrondie par défaut, la place couperait le texte.
	return with(LocalDensity.current) { text.size.width.toDp() + Padding * 2 + 1.dp }.coerceIn(minimumWidth(height), maxWidth)
}

fun ImageBitmap.widthAt(height: Dp): Dp = height * (width.toFloat() / this.height)

/** Un nom long se tasse avant d'être coupé. */
private fun textStyle(text: String, height: Dp): TextStyle {
	val size = height.value * 0.57f * (6f / text.length.coerceAtLeast(6)).coerceAtLeast(0.6f)
	return Type.bodyLarge.bold.copy(fontSize = size.sp, lineHeight = size.sp * 1.1f)
}

/** Place réservée au pictogramme de [LineLabel]. */
val LineLabelBadgeWidth = 56.dp

@Composable
fun RowScope.LineLabel(line: Line, subtitle: String? = null) {
	Box(Modifier.widthIn(min = LineLabelBadgeWidth)) { LineBadge(line, 30.dp) }
	Column(Modifier.weight(1f)) {
		Text(line.label, style = Type.bodyMedium.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
		if (subtitle != null) Text(subtitle, color = scheme.onSurfaceVariant, style = Type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

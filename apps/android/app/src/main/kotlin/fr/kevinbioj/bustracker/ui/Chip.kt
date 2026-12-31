package fr.kevinbioj.bustracker.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.support.Hue

enum class Tone(val background: Color?) {
	NEUTRAL(null),
	GREEN(Color(Hue.GREEN)),
	ORANGE(Color(Hue.ORANGE)),
	RED(Color(Hue.RED)),
	SKY(Color(Hue.SKY)),
	AMBER(Color(0xFFD97706)),
	BRANDING(Branding);

	val fill: Color @Composable get() = background ?: scheme.surfaceContainerHighest
	val content: Color @Composable get() = if (background == null) scheme.onSurface else Color.White

	companion object {
		fun of(isAvailable: Boolean?): Tone = when (isAvailable) {
			true -> SKY
			false -> RED
			null -> NEUTRAL
		}
	}
}

val ChipSize = 28.dp

@Composable
fun Chip(
	text: String,
	symbol: ImageVector? = null,
	tone: Tone = Tone.NEUTRAL,
	isFolded: Boolean = false,
	description: String? = null,
	shape: Shape = CircleShape,
	opticalOffset: Dp = 0.dp,
	opensDetails: Boolean = false,
	onClick: (() -> Unit)? = null,
) {
	ChipBox(tone, description, padding = if (isFolded) 0.dp else 10.dp, shape = shape, onClick = onClick) {
		if (symbol != null) Symbol(symbol, 17.dp, tone.content, Modifier.offset(x = opticalOffset))
		AnimatedVisibility(!isFolded, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Text(text, Modifier.padding(start = if (symbol == null) 0.dp else 5.dp), tone.content, style = Type.labelLarge.semibold, maxLines = 1)
				if (opensDetails) Symbol(Symbols.next, 16.dp, tone.content)
			}
		}
	}
}

@Composable
fun ChipBox(
	tone: Tone,
	description: String?,
	padding: Dp,
	spacing: Dp = 0.dp,
	shape: Shape = CircleShape,
	onClick: (() -> Unit)?,
	content: @Composable RowScope.() -> Unit,
) {
	Row(
		Modifier.clip(shape).tappable(onClick = onClick).defaultMinSize(ChipSize, ChipSize).background(tone.fill).padding(horizontal = padding)
			.then(if (description == null) Modifier else Modifier.semantics(mergeDescendants = true) { contentDescription = description }),
		Arrangement.spacedBy(spacing, Alignment.CenterHorizontally),
		Alignment.CenterVertically,
		content,
	)
}

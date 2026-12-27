package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.support.Hue

enum class Tone(val background: Color?) {
	NEUTRAL(null),
	GREEN(Color(Hue.GREEN)),
	ORANGE(Color(Hue.ORANGE)),
	RED(Color(Hue.RED)),
	SKY(Color(0xFF0369A1)),
	AMBER(Color(0xFFD97706)),
	BRANDING(Branding);

	val fill: Color @Composable get() = background ?: scheme.surfaceContainerHighest
	val content: Color @Composable get() = if (background == null) scheme.onSurface else Color.White

	companion object {
		/** Équipement présent, absent ou inconnu. */
		fun of(isAvailable: Boolean?): Tone = when (isAvailable) {
			true -> SKY
			false -> RED
			null -> NEUTRAL
		}
	}
}

@Composable
fun Chip(text: String, symbol: ImageVector? = null, tone: Tone = Tone.NEUTRAL, onClick: (() -> Unit)? = null) {
	Row(
		Modifier.clip(MaterialTheme.shapes.small).tappable(onClick = onClick).height(28.dp).background(tone.fill).padding(horizontal = 8.dp),
		Arrangement.spacedBy(4.dp),
		Alignment.CenterVertically,
	) {
		if (symbol != null) Symbol(symbol, 16.dp, tone.content)
		Text(text, color = tone.content, style = Type.labelMedium.digits, maxLines = 1)
	}
}

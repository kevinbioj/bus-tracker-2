package fr.kevinbioj.bustracker.journeys

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.palette

enum class CallStatus {
	SCHEDULED, UNSCHEDULED, SKIPPED;

	@Composable
	fun color(isRealtime: Boolean): Color = when (this) {
		SKIPPED -> palette.cancelled
		UNSCHEDULED -> palette.extraCall
		SCHEDULED -> if (isRealtime) palette.onTime else palette.label
	}
}

/** Les ondes partent de l'heure, à droite, comme sur la version web. */
@Composable
fun RealtimeMark(tint: Color) = Symbol(Symbols.realtime, 11.dp, tint, Modifier.scale(-1f, 1f), "Temps réel")

@Composable
fun PlatformBadge(code: String) {
	Box(
		Modifier.defaultMinSize(18.dp, 18.dp).background(palette.label.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
			.padding(horizontal = 5.dp).semantics { contentDescription = "Quai $code" },
		Alignment.Center,
	) { Text(code, color = palette.background, style = Type.caption.bold) }
}

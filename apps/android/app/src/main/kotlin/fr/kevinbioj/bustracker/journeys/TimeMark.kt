package fr.kevinbioj.bustracker.journeys

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits

/** Heure ou temps restant, précédé des ondes du temps réel. */
@Composable
fun TimeMark(text: String, color: Color, style: TextStyle, isRealtime: Boolean, isStruck: Boolean) {
	Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
		// Les ondes partent de l'heure, à droite, comme sur la version web.
		if (isRealtime) Symbol(Symbols.realtime, 11.dp, color, Modifier.scale(-1f, 1f), string(R.string.real_time))
		Text(text, color = color, style = style.bold.digits, textDecoration = TextDecoration.LineThrough.takeIf { isStruck })
	}
}

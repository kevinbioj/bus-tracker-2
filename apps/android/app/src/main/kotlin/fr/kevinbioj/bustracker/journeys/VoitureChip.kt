package fr.kevinbioj.bustracker.journeys

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.tappable

/** Service du véhicule sur la journée. Son numéro ressemble à d'autres : le toucher dit ce que c'est. */
@Composable
fun VoitureChip(number: String) {
	var isExpanded by rememberSaveable { mutableStateOf(false) }
	Row(
		Modifier.clip(RoundedCornerShape(6.dp)).tappable { isExpanded = !isExpanded }.height(20.dp)
			.background(scheme.onSurface.copy(alpha = 0.18f)).padding(horizontal = 6.dp)
			.clearAndSetSemantics { contentDescription = string(R.string.voiture_number, number) },
		verticalAlignment = Alignment.CenterVertically,
	) {
		AnimatedVisibility(isExpanded) { Text(string(R.string.voiture), Modifier.padding(end = 4.dp), color = scheme.onSurface, style = Type.bodySmall.bold, maxLines = 1) }
		Text(number, color = scheme.onSurface, style = Type.bodySmall.bold.copy(fontFamily = FontFamily.Monospace), maxLines = 1)
	}
}

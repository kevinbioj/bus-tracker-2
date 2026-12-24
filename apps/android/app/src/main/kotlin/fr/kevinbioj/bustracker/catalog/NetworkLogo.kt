package fr.kevinbioj.bustracker.catalog

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.support.parseHex
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.rememberRemoteImage
import fr.kevinbioj.bustracker.ui.semibold

@Composable
fun NetworkLogo(network: Network?, modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center) {
	val isDark = palette.isDark
	val href = network?.logoHref(isDark)
	if (network != null && href != null) {
		// Un logo pensé pour un fond clair garde le sien.
		val needsBackdrop = isDark && network.darkModeLogoHref == null
		val image = rememberRemoteImage(href).value
		Box(
			modifier.then(
				if (needsBackdrop) Modifier.background(Color.White, RoundedCornerShape(5.dp)).padding(3.dp) else Modifier,
			),
			alignment,
		) {
			if (image != null) Image(image, network.name, Modifier.matchParentSize(), alignment, ContentScale.Fit)
		}
	} else {
		val color = parseHex(network?.color)?.let { Color(it) } ?: palette.secondary
		Box(modifier.background(color.copy(alpha = 0.15f), RoundedCornerShape(8.dp)), Alignment.Center) {
			Symbol(Symbols.bus, 18.dp, color)
		}
	}
}

val NetworkLogoWidth = 58.dp

@Composable
fun RowScope.NetworkLabel(network: Network) {
	NetworkLogo(network, Modifier.size(NetworkLogoWidth, 36.dp))
	Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
		Text(network.name, style = Type.body.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
		network.authority?.let { Text(it, color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
	}
}

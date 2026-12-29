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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.scheme

@Composable
fun PlatformBadge(code: String) {
	Box(
		Modifier.defaultMinSize(18.dp, 18.dp).background(scheme.onSurface.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
			.padding(horizontal = 5.dp).semantics { contentDescription = string(R.string.platform_code, code) },
		Alignment.Center,
	) { Text(code, color = scheme.surface, style = Type.bodySmall.bold) }
}

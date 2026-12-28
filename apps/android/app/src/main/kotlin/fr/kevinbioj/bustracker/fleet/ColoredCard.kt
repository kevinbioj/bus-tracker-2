package fr.kevinbioj.bustracker.fleet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LocalIsOnLineColor
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.tappable

/** Carte pleine largeur aux couleurs d'une ligne, comme dans les listes de la version web. */
@Composable
fun ColoredCard(
	line: Line?,
	minHeight: Dp = 64.dp,
	/** Pour un historique, qui en aligne des dizaines. */
	isCompact: Boolean = false,
	spacing: Dp = 12.dp,
	onClick: (() -> Unit)? = null,
	onLongClick: (() -> Unit)? = null,
	content: @Composable RowScope.() -> Unit,
) {
	val color = line?.let { Color(it.colors.foreground) } ?: scheme.onSurface
	CompositionLocalProvider(LocalContentColor provides color, LocalIsOnLineColor provides (line != null)) {
		Row(
			Modifier.padding(horizontal = 16.dp, vertical = if (isCompact) 2.dp else 3.dp).fillMaxWidth()
				.clip(if (isCompact) MaterialTheme.shapes.small else MaterialTheme.shapes.medium)
				.background(line?.let { Color(it.colors.background) } ?: scheme.surfaceContainerHigh)
				.tappable(onLongClick = onLongClick, onClick = onClick)
				.defaultMinSize(minHeight = minHeight).padding(horizontal = 12.dp, vertical = 4.dp),
			Arrangement.spacedBy(spacing),
			Alignment.CenterVertically,
			content,
		)
	}
}

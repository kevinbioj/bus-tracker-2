package fr.kevinbioj.bustracker.journeys

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActionButton
import fr.kevinbioj.bustracker.ui.Banner
import fr.kevinbioj.bustracker.ui.ChipRow
import fr.kevinbioj.bustracker.ui.RowChip
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.tappable

@Composable
internal fun JourneyScreen(
	title: CharSequence,
	subtitle: CharSequence?,
	voitureNumber: String?,
	girouette: Girouette?,
	network: Network?,
	line: Line?,
	chips: List<RowChip>,
	canFollow: Boolean,
	overlay: (@Composable () -> Unit)?,
	state: LazyListState,
	onTitleClick: (() -> Unit)? = null,
	fling: FlingBehavior = ScrollableDefaults.flingBehavior(),
	content: LazyListScope.() -> Unit,
) {
	val showsVoiture = LocalModel.current.settings.showVoitureNumber
	Screen(
		title = title,
		onTitleClick = onTitleClick,
		titleBadge = voitureNumber?.takeIf { showsVoiture }?.let { { VoitureChip(it) } },
		subtitle = subtitle,
		banner = girouette?.let { Banner(GirouettePane) { GirouetteView(it) } },
		emblem = network?.let { { NetworkButton(it) } },
		// Hors de la liste, qui s'ouvre au milieu de la desserte.
		header = {
			Column {
				if (chips.isNotEmpty()) ChipRow(chips, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).fillMaxWidth().height(30.dp))
				if (canFollow || line != null) Actions(line, canFollow)
			}
		},
		overlay = overlay,
		state = state,
		fling = fling,
		content = content,
	)
}

@Composable
private fun NetworkButton(network: Network) {
	val model = LocalModel.current
	Box(
		Modifier.height(44.dp).tappable(string(R.string.shows_the_whole_network_on_the_map)) { model.showNetworkOnMap(network.id) },
		Alignment.CenterStart,
	) {
		if (network.logoHref != null) NetworkLogo(network, Modifier.size(76.dp, 32.dp), Alignment.CenterStart)
		else Text(network.name, Modifier.widthIn(max = 76.dp), style = Type.bodySmall.bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
private fun Actions(line: Line?, canFollow: Boolean) {
	val model = LocalModel.current
	val isFollowing = model.navigator.isFollowing
	Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
		if (canFollow) {
			ActionButton(
				if (isFollowing) string(R.string.following) else string(R.string.follow), if (isFollowing) Symbols.following else Symbols.follow,
				Modifier.weight(1f), isFollowing, onClick = model::toggleFollow,
			)
		}
		if (line != null) ActionButton(string(R.string.view_line), Symbols.line, Modifier.weight(1f)) { model.showOnMap(line) }
	}
}

internal fun mission(code: String?): AnnotatedString = buildAnnotatedString {
	code?.let { withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(it) } }
}

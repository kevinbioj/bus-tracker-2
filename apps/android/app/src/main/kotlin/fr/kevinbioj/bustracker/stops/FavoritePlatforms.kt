package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.Favorite
import fr.kevinbioj.bustracker.catalog.FavoriteBarButton
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.catalog.isFavorite
import fr.kevinbioj.bustracker.catalog.lineBadgeWidth
import fr.kevinbioj.bustracker.catalog.toggle
import fr.kevinbioj.bustracker.journeys.PlatformBadge
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold

val StopBadgeHeight = 22.dp
private val MaximumBadgeWidth = 72.dp

@Composable
fun StopFavoriteButton(board: StopBoard) {
	val station = board.stop
	var platforms by remember(station.ref) { mutableStateOf(emptyList<StopResult>()) }
	ActiveEffect(station.ref) { platforms = StopSearch.platforms(station) }
	val platform = platforms.firstOrNull { it.ref == board.stopPoint?.ref }
	when {
		platform != null -> FavoriteBarButton(Favorite.Platform(platform.ref, station.ref))
		platforms.isEmpty() || board.stopPoint != null -> FavoriteBarButton(Favorite.Stop(station.ref))
		else -> PlatformsButton(station, platforms)
	}
}

@Composable
private fun PlatformsButton(station: StopBoard.Stop, platforms: List<StopResult>) {
	val settings = LocalModel.current.settings
	var isPresented by remember { mutableStateOf(false) }
	val isMarked = settings.isFavorite(Favorite.Stop(station.ref)) ||
		platforms.any { settings.isFavorite(Favorite.Platform(it.ref, station.ref)) }
	if (isMarked) BarButton(string(R.string.edit_favorites), Symbols.star) { isPresented = true }
	else BarButton(string(R.string.add_to_favorites), Symbols.starOutline) { isPresented = true }
	ModalSheet(isPresented, { isPresented = false }) { PlatformsScreen(station, platforms) }
}

@Composable
private fun PlatformsScreen(station: StopBoard.Stop, platforms: List<StopResult>) {
	val servesSeveralNetworks = platforms.flatMap { it.networks }.distinctBy { it.id }.size > 1
	Screen(string(R.string.add_to_favorites)) {
		section(station.name, items = listOf(null) + platforms, key = { it?.ref ?: station.ref }) { platform ->
			if (platform == null) {
				ChoiceRow(Favorite.Stop(station.ref)) { Text(string(R.string.whole_station), style = Type.bodyLarge) }
			} else {
				ChoiceRow(Favorite.Platform(platform.ref, station.ref)) {
					platform.platformCode?.let { PlatformBadge(it) }
					if (platform.temporary) Text(string(R.string.temporary_stop), color = palette.extraCall, style = Type.labelMedium)
					PlatformLines(platform, showsLogos = servesSeveralNetworks)
				}
			}
		}
	}
}

@Composable
private fun ChoiceRow(favorite: Favorite, content: @Composable () -> Unit) {
	val settings = LocalModel.current.settings
	val isFavorite = settings.isFavorite(favorite)
	ListRow({ settings.toggle(favorite) }, ticks = true, role = Role.Checkbox) {
		Column(Modifier.weight(1f).semantics { toggleableState = ToggleableState(isFavorite) }, Arrangement.spacedBy(6.dp)) { content() }
		Checkbox(isFavorite, onCheckedChange = null)
	}
}

@Composable
fun PlatformLines(platform: StopResult, limit: Int = Int.MAX_VALUE, showsLogos: Boolean = true) {
	val catalog = LocalModel.current.catalog
	val services = platform.services
	val shown = services.take(limit)
	Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
		for ((networkId, rows) in shown.groupBy { it.networkId }) {
			val hiddenCount = if (rows.last() == shown.last()) services.size - shown.size else 0
			if (showsLogos) BesideLogo(catalog.network(networkId)) { ServiceRows(rows, hiddenCount) } else ServiceRows(rows, hiddenCount)
		}
	}
}

@Composable
private fun ServiceRows(services: List<Service>, hiddenCount: Int) {
	val badgeWidth = services.maxOf { lineBadgeWidth(it.line, StopBadgeHeight, MaximumBadgeWidth) }
	Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
		services.forEachIndexed { index, service ->
			Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
				Box(Modifier.width(badgeWidth)) { LineBadge(service.line, StopBadgeHeight, MaximumBadgeWidth) }
				Text(
					service.destination, Modifier.weight(1f, fill = false), style = Type.bodyMedium, maxLines = 1,
					overflow = TextOverflow.Ellipsis,
				)
				if (hiddenCount > 0 && index == services.lastIndex) {
					val description = if (hiddenCount == 1) string(R.string.and_one_more_line) else string(R.string.and_more_lines, hiddenCount)
					Text(
						"+ $hiddenCount", Modifier.semantics { contentDescription = description }, scheme.onSurfaceVariant,
						style = Type.bodyMedium.semibold,
					)
				}
			}
		}
	}
}

@Composable
fun BesideLogo(network: Network?, content: @Composable () -> Unit) {
	val rule = scheme.outlineVariant
	Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		NetworkLogo(network, Modifier.size(44.dp, StopBadgeHeight))
		Box(
			Modifier.weight(1f).drawBehind { drawLine(rule, Offset.Zero, Offset(0f, size.height), 1.dp.toPx()) }.padding(start = 9.dp),
		) { content() }
	}
}

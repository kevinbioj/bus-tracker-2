package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.SheetRoute
import fr.kevinbioj.bustracker.catalog.Favorite
import fr.kevinbioj.bustracker.catalog.FavoriteMark
import fr.kevinbioj.bustracker.catalog.FavoriteRow
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.catalog.lineBadgeWidth
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.semibold

private val BadgeHeight = 22.dp
private val MaximumBadgeWidth = 72.dp

@Composable
fun StopResultRow(stop: StopResult, favorite: Favorite = Favorite.Stop(stop.ref)) {
	val model = LocalModel.current
	FavoriteRow(favorite) { openMenu ->
		ListRow({ model.showOnMap(SheetRoute.Stop(stop.ref)) }, openMenu) {
			Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
					Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
						Text(stop.name, Modifier.weight(1f, fill = false), style = Type.bodyLarge.semibold)
						stop.platformCode?.let { PlatformBadge(it) }
					}
					FavoriteMark(favorite)
				}
				if (stop.hasDestinations) {
					PlatformLines(stop, limit = 2)
				} else {
					for (network in stop.networks) NetworkLines(model.catalog.network(network.id), network.lines.map { it.line })
				}
			}
		}
	}
}

@Composable
private fun NetworkLines(network: Network?, lines: List<Line>) {
	if (lines.isEmpty()) return NetworkLogo(network, Modifier.size(44.dp, BadgeHeight))
	BesideLogo(network) { LineBadges(lines) }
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
	val badgeWidth = services.maxOf { lineBadgeWidth(it.line, BadgeHeight, MaximumBadgeWidth) }
	Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
		services.forEachIndexed { index, service ->
			Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
				Box(Modifier.width(badgeWidth)) { LineBadge(service.line, BadgeHeight, MaximumBadgeWidth) }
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
private fun BesideLogo(network: Network?, content: @Composable () -> Unit) {
	val rule = scheme.outlineVariant
	Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		NetworkLogo(network, Modifier.size(44.dp, BadgeHeight))
		Box(
			Modifier.weight(1f).drawBehind { drawLine(rule, Offset.Zero, Offset(0f, size.height), 1.dp.toPx()) }.padding(start = 9.dp),
		) { content() }
	}
}

@Composable
fun LineBadges(lines: List<Line>, modifier: Modifier = Modifier) {
	FlowRow(modifier, Arrangement.spacedBy(4.dp), Arrangement.spacedBy(4.dp)) {
		for (line in lines) LineBadge(line, BadgeHeight, MaximumBadgeWidth)
	}
}

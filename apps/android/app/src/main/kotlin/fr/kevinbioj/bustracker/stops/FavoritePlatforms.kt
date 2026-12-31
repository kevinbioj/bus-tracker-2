package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.Favorite
import fr.kevinbioj.bustracker.catalog.FavoriteBarButton
import fr.kevinbioj.bustracker.catalog.isFavorite
import fr.kevinbioj.bustracker.catalog.starSymbol
import fr.kevinbioj.bustracker.catalog.toggle
import fr.kevinbioj.bustracker.support.retry
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.CheckRow
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section

@Composable
fun StopFavoriteButton(board: StopBoard) {
	val station = board.stop
	var platforms by remember(station.ref) { mutableStateOf(emptyList<StopResult>()) }
	ActiveEffect(station.ref) { platforms = retry(seconds = 30) { StopSearch.platforms(station) } }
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
	BarButton(string(if (isMarked) R.string.edit_favorites else R.string.add_to_favorites), starSymbol(isMarked)) { isPresented = true }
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
	CheckRow(settings.isFavorite(favorite), { settings.toggle(favorite) }) {
		Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
	}
}

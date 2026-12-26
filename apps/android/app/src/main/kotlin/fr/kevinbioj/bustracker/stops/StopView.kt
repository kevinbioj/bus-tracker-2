package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.alerts.AlertsButton
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.fleet.NotesButton
import fr.kevinbioj.bustracker.journeys.PlatformBadge
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.Chip
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Segmented
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Tone
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.rememberNow

@Composable
fun StopView(ref: String) {
	val model = LocalModel.current
	val key = model.live.boardKey(ref)
	val isArrivals = key.direction == BoardDirection.ARRIVALS
	val board = model.live.board(ref)
	val known = model.live.describedBy(ref)
	val code = known?.code?.takeIf { model.settings.showStopCode }
	val now by rememberNow(5000)

	Screen(
		title = known?.name.orEmpty(),
		subtitle = code,
		isTitleAlone = code == null,
		// Depuis un quai aussi, c'est sa station qu'on retrouve en favori.
		leading = known?.stop?.ref?.let { station -> { FavoriteStopButton(station) } },
		titleBadge = known?.stopPoint?.platformCode?.let { { PlatformBadge(it) } },
	) {
		item(key = "header") { StopHeader(key, known) }
		when (board) {
			is Remote.Loaded -> {
				departures(board.value.departures, model.catalog, now, isArrivals, onPlatform = board.value.stopPoint != null, stopRef = ref)
				if (board.value.departures.isEmpty()) {
					message(if (isArrivals) "Aucune arrivée dans les deux prochaines heures." else "Aucun passage dans les deux prochaines heures.")
				}
			}
			Remote.Unavailable -> message("Les prochains passages de cet arrêt sont indisponibles.")
			Remote.Loading -> item { Loading() }
		}
	}
}

@Composable
private fun FavoriteStopButton(ref: String) {
	val settings = LocalModel.current.settings
	if (settings.isFavoriteStop(ref)) BarButton("Retirer des favoris", Symbols.star) { settings.toggleFavoriteStop(ref) }
	else BarButton("Mettre en favori", Symbols.starOutline) { settings.toggleFavoriteStop(ref) }
}

/** Rien ne s'affiche ici pour la plupart des arrêts : une ligne vide laisserait un trou sous le titre. */
@Composable
private fun StopHeader(key: BoardKey, board: StopBoard?) {
	val model = LocalModel.current
	val alerts = model.live.stopAlerts[key.ref].orEmpty()
	val networkIds = board?.stop?.networkIds.orEmpty()
	val hasNotes = networkIds.any { model.catalog.notes(it).isNotEmpty() }
	LaunchedEffect(networkIds) { networkIds.forEach { model.catalog.loadNotes(it) } }
	val showsWheelchair = model.settings.showWheelchair && board != null
	Column(Modifier.padding(horizontal = 16.dp)) {
		if (hasNotes || alerts.isNotEmpty() || showsWheelchair) {
			FlowRow(
				Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically,
			) {
				if (showsWheelchair) WheelchairChip(board.shared { it.wheelchairBoarding })
				AlertsButton("Perturbations à l'arrêt", alerts)
				NotesButton(networkIds)
			}
		}
		if (board?.stop?.arrivals == true) {
			Segmented(
				listOf(BoardDirection.DEPARTURES to "Départs", BoardDirection.ARRIVALS to "Arrivées"), key.direction, Modifier.padding(vertical = 8.dp),
			) { model.live.showBoard(key.copy(direction = it)) }
		}
	}
}

@Composable
private fun WheelchairChip(isAccessible: Boolean?) = when (isAccessible) {
	true -> Chip("Accessible", Symbols.wheelchair, Tone.SKY)
	false -> Chip("Non accessible", Symbols.wheelchair, Tone.RED)
	null -> Chip("Inconnu", Symbols.wheelchair)
}

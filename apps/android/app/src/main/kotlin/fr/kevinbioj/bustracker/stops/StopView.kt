package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.alerts.AlertsButton
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.NotesButton
import fr.kevinbioj.bustracker.catalog.attributions
import fr.kevinbioj.bustracker.catalog.rememberAttributions
import fr.kevinbioj.bustracker.catalog.rememberNotes
import fr.kevinbioj.bustracker.journeys.PlatformBadge
import fr.kevinbioj.bustracker.support.Remote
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
	val attributions = rememberAttributions(known?.stop?.networkIds.orEmpty())
	val now by rememberNow()

	Screen(
		title = known?.name.orEmpty(),
		subtitle = code,
		actions = known?.let { { StopFavoriteButton(it) } },
		titleBadge = known?.stopPoint?.platformCode?.let { { PlatformBadge(it) } },
	) {
		item(key = "header") { StopHeader(key, known) }
		when (board) {
			is Remote.Loaded -> {
				departures(board.value.departures, model.catalog, now, isArrivals, onPlatform = board.value.stopPoint != null, stopRef = ref)
				if (board.value.departures.isEmpty()) {
					message(if (isArrivals) "Aucune arrivée dans les deux prochaines heures." else "Aucun passage dans les deux prochaines heures.")
				}
				attributions(attributions)
			}
			Remote.Unavailable -> message("Les prochains passages de cet arrêt sont indisponibles.")
			Remote.Loading -> item { Loading() }
		}
	}
}

/** Rien ne s'affiche ici pour la plupart des arrêts : une ligne vide laisserait un trou sous le titre. */
@Composable
private fun StopHeader(key: BoardKey, board: StopBoard?) {
	val model = LocalModel.current
	val alerts = model.live.stopAlerts[key.ref].orEmpty()
	val notes = rememberNotes(board?.stop?.networkIds.orEmpty())
	val showsWheelchair = model.settings.showWheelchair && board != null
	val navigate = LocalNavigate.current
	val station = board?.takeIf { it.stopPoint != null && it.stop.stopPoints.size > 1 }?.stop?.ref
	Column(Modifier.padding(horizontal = 16.dp)) {
		if (!notes.isEmpty || alerts.isNotEmpty() || showsWheelchair || station != null) {
			FlowRow(
				Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically,
			) {
				if (showsWheelchair) WheelchairChip(board.shared { it.wheelchairBoarding })
				AlertsButton("Perturbations à l'arrêt", alerts)
				NotesButton(notes)
				if (station != null) Chip("Toute la station", Symbols.signpost) { navigate(Route.Stop(station)) }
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
private fun WheelchairChip(isAccessible: Boolean?) {
	val label = when (isAccessible) {
		true -> "Accessible"
		false -> "Non accessible"
		null -> "Inconnu"
	}
	Chip(label, Symbols.wheelchair, Tone.of(isAccessible))
}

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
import fr.kevinbioj.bustracker.R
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
import fr.kevinbioj.bustracker.support.string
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
					message(if (isArrivals) string(R.string.no_arrival_within_the_next_two_hours) else string(R.string.no_departure_within_the_next_two_hours))
				}
				attributions(attributions)
			}
			Remote.Unavailable -> message(string(R.string.upcoming_departures_are_unavailable_for_this_stop))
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
				AlertsButton(string(R.string.disruptions_at_this_stop), alerts)
				NotesButton(notes)
				if (station != null) Chip(string(R.string.whole_station), Symbols.signpost) { navigate(Route.Stop(station)) }
			}
		}
		if (board?.stop?.arrivals == true) {
			Segmented(
				listOf(BoardDirection.DEPARTURES to string(R.string.departures), BoardDirection.ARRIVALS to string(R.string.arrivals)), key.direction, Modifier.padding(vertical = 8.dp),
			) { model.live.showBoard(key.copy(direction = it)) }
		}
	}
}

@Composable
private fun WheelchairChip(isAccessible: Boolean?) {
	val label = when (isAccessible) {
		true -> string(R.string.accessible)
		false -> string(R.string.not_accessible)
		null -> string(R.string.unknown)
	}
	Chip(label, Symbols.wheelchair, Tone.of(isAccessible))
}

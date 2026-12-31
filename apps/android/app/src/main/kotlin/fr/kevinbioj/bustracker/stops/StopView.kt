package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.alerts.alertsChip
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.attributions
import fr.kevinbioj.bustracker.catalog.notesChip
import fr.kevinbioj.bustracker.catalog.rememberAttributions
import fr.kevinbioj.bustracker.catalog.rememberNotes
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Chip
import fr.kevinbioj.bustracker.ui.ChipRow
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.RowChip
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

@Composable
private fun StopHeader(key: BoardKey, board: StopBoard?) {
	val model = LocalModel.current
	val alerts = model.live.stopAlerts[key.ref].orEmpty()
	val chips = listOfNotNull(
		board?.takeIf { model.settings.showWheelchair }?.let { accessibilityChip(it.shared(StopPoint::wheelchairBoarding)) },
		alertsChip(string(R.string.disruptions_at_this_stop), alerts),
		notesChip(rememberNotes(board?.stop?.networkIds.orEmpty())),
	)
	val station = board?.takeIf { it.stopPoint != null && it.stop.stopPoints.size > 1 }?.stop?.ref
	Column(Modifier.padding(horizontal = 16.dp)) {
		if (chips.isNotEmpty() || station != null) {
			ChipRow(chips, Modifier.padding(vertical = 8.dp), trailing = station?.let(::stationChip))
		}
		if (board?.stop?.arrivals == true) {
			Segmented(
				listOf(BoardDirection.DEPARTURES to string(R.string.departures), BoardDirection.ARRIVALS to string(R.string.arrivals)), key.direction, Modifier.padding(vertical = 8.dp),
			) { model.live.showBoard(key.copy(direction = it)) }
		}
	}
}

private fun accessibilityChip(isAccessible: Boolean?) = RowChip("wheelchair", RowChip.Folding.WHEN_SHORT_OF_SPACE) { state ->
	val label = when (isAccessible) {
		true -> string(R.string.accessible)
		false -> string(R.string.not_accessible)
		null -> string(R.string.unknown)
	}
	Chip(label, Symbols.wheelchair, Tone.of(isAccessible), state.isFolded, label, onClick = state.toggle)
}

private fun stationChip(ref: String) = RowChip("station", RowChip.Folding.WHEN_ANOTHER_EXPANDS) { state ->
	val navigate = LocalNavigate.current
	val label = string(R.string.view_station)
	Chip(label, Symbols.signpost, isFolded = state.isFolded, description = label, shape = MaterialTheme.shapes.small) { navigate(Route.Stop(ref)) }
}

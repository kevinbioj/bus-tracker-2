package fr.kevinbioj.bustracker.journeys

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.attributions
import fr.kevinbioj.bustracker.catalog.rememberAttributions
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.stops.journeyNote
import fr.kevinbioj.bustracker.stops.noteColor
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.support.updated
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.darkPalette
import fr.kevinbioj.bustracker.ui.poll
import fr.kevinbioj.bustracker.ui.rememberNow
import fr.kevinbioj.bustracker.ui.rememberPolled
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun ScheduledJourneyView(stopRef: String, touched: Departure) {
	val model = LocalModel.current
	// Le tableau, toujours rafraîchi derrière cet écran, en sait plus que le passage touché, tant qu'il y figure.
	val known = model.live.board(stopRef).value?.departures.orEmpty() + model.live.nearby?.departures?.value.orEmpty()
	val departure = known.firstOrNull { it.isSameJourney(touched) } ?: touched
	val line = model.catalog.line(departure.lineId)
	val attributions = rememberAttributions(listOfNotNull(line?.networkId))
	val now by rememberNow()
	val state = rememberLazyListState()
	var loaded by remember { mutableStateOf<Remote<List<Call>>>(Remote.Loading) }
	var fares by remember { mutableStateOf<JourneyFares?>(null) }
	ActiveEffect {
		val endpoint = touched.date?.scheduledCalls(stopRef)
		if (endpoint == null) {
			loaded = Remote.Unavailable
			return@ActiveEffect
		}
		poll(15) {
			val response = API.fetch(endpoint)
			fares = response?.fares ?: fares
			val found = response?.calls?.ifEmpty { null }
			loaded = loaded.updated(found?.recalling(loaded.value.orEmpty()))
		}
	}
	val alerts = rememberPolled(departure.alerts()?.url, seconds = 30) { departure.alerts()?.let { API.fetch(it) }?.items }.value.orEmpty()
	val scheduled = loaded.value.orEmpty()
	val boardingOrder = departure.orderIn(scheduled)
	val boardingIndex = scheduled.indexOfFirst { it.stopOrder == boardingOrder }
	val calls = scheduled.announcedBy(departure, boardingOrder)
	// Une fois pour toutes, et non à chaque réponse : la liste échapperait sinon à qui la fait défiler.
	LaunchedEffect(loaded.value != null) {
		if (boardingIndex <= 0) return@LaunchedEffect
		// La feuille change encore de hauteur en s'ouvrant : l'arrêt reste en tête tant qu'on n'a pas fait défiler la liste.
		val alignment = launch { snapshotFlow { state.layoutInfo.viewportSize.height }.collect { state.scrollToItem(boardingIndex) } }
		state.interactionSource.interactions.first { it is DragInteraction.Start }
		alignment.cancel()
	}

	val note = departure.journeyNote?.let { buildAnnotatedString { withStyle(SpanStyle(departure.noteColor(darkPalette))) { append(it) } } }
	val identity = departure.missionCode?.let(::mission) ?: departure.journeyNumber
	JourneyScreen(
		title = identity ?: note ?: "",
		subtitle = note.takeIf { identity != null },
		voitureNumber = departure.voitureNumber,
		girouette = rememberGirouette(departure, line),
		network = model.catalog.network(line?.networkId),
		line = line,
		chips = scheduledChips(departure, JourneyCalls(scheduled, fares), boardingOrder, alerts, listOfNotNull(line?.networkId)),
		canFollow = false,
		overlay = when (loaded) {
			Remote.Loading -> ({ Loading() })
			Remote.Unavailable -> ({ Unavailable(string(R.string.stops_unavailable), Symbols.busOutline, string(R.string.the_stops_of_this_trip_are_not_known)) })
			else -> null
		},
		state = state,
	) {
		itemsIndexed(calls, key = { _, call -> call.stopOrder }) { index, call ->
			CallRow(
				CallState(
					call, line?.type, isJourneyCanceled = departure.canceled, isPast = call.departure.best.instant < now.minusSeconds(60),
					isCurrent = index == 0, isLast = index == calls.lastIndex, isBoarding = call.stopOrder == boardingOrder, now = now,
				),
				line, isFirst = index == 0, hasPrevious = index > 0, CallFade(index, next = boardingIndex),
			)
		}
		if (calls.isNotEmpty()) attributions(attributions)
	}
}

@Composable
private fun rememberGirouette(departure: Departure, line: Line?): Girouette {
	var custom by remember { mutableStateOf<Remote<Girouette>>(Remote.Loading) }
	ActiveEffect(departure.girouette()?.url) {
		val found = departure.girouette()?.let { API.fetch(it) }
		custom = if (found != null) Remote.of(found.girouette) else custom.updated(null)
	}
	return when (val girouette = custom) {
		Remote.Loading -> Girouette()
		Remote.Unavailable -> automaticGirouette(line, departure.headsign)
		is Remote.Loaded -> girouette.value
	}
}

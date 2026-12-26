package fr.kevinbioj.bustracker.journeys

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.stops.accent
import fr.kevinbioj.bustracker.stops.isSkipped
import fr.kevinbioj.bustracker.stops.note
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.rememberNow
import fr.kevinbioj.bustracker.ui.tappable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
private data class ScheduledCalls(val calls: List<Call> = emptyList())

private const val RETRY_DELAY = 10_000L

/** Desserte d'une course sans véhicule, ouverte sur l'arrêt d'où l'on vient : les précédents se découvrent en remontant. */
@Composable
fun ScheduledJourneyView(stopRef: String, touched: Departure) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	// Le tableau, toujours rafraîchi derrière cet écran, en sait plus que le passage touché, tant qu'il y figure.
	val known = model.live.board(stopRef).value?.departures.orEmpty() + model.live.nearby?.departures?.value.orEmpty()
	val departure = known.firstOrNull { it.isSameJourney(touched) } ?: touched
	val line = model.catalog.line(departure.lineId)
	val now by rememberNow(5000)
	val state = rememberLazyListState()
	var loaded by remember { mutableStateOf<Remote<List<Call>>>(Remote.Loading) }
	LaunchedEffect(Unit) {
		val endpoint = Endpoint.of<ScheduledCalls>(
			"stops", stopRef, "journey-calls",
			query = listOf("journeyRef" to touched.journeyRef.orEmpty(), "serviceDate" to touched.serviceDate.orEmpty()),
		)
		// L'horaire théorique ne change pas : une réponse suffit.
		while (loaded.value == null) {
			loaded = Remote.of(API.fetch(endpoint)?.calls?.ifEmpty { null })
			if (loaded.value == null) delay(RETRY_DELAY)
		}
	}
	val scheduled = loaded.value.orEmpty()
	val boardingOrder = departure.orderIn(scheduled)
	LaunchedEffect(loaded) {
		val index = scheduled.indexOfFirst { it.stopOrder == boardingOrder }
		if (index <= 0) return@LaunchedEffect
		// La feuille change encore de hauteur en s'ouvrant : l'arrêt reste en tête tant qu'on n'a pas fait défiler la liste.
		val alignment = launch { snapshotFlow { state.layoutInfo.viewportSize.height }.collect { state.scrollToItem(index) } }
		state.interactionSource.interactions.first { it is DragInteraction.Start }
		alignment.cancel()
	}

	val note = departure.note()
	val accent = departure.accent
	val subtitle = note?.let { buildAnnotatedString { withStyle(SpanStyle(accent)) { append(it) } } } ?: departure.missionCode ?: departure.journeyNumber
	Screen(
		title = departure.destination ?: departure.stopName,
		subtitle = subtitle,
		isTitleAlone = subtitle == null,
		isTitleLeading = true,
		emblem = { Box(Modifier.padding(vertical = 8.dp)) { LineBadge(line, 28.dp, 64.dp) } },
		overlay = when (loaded) {
			Remote.Loading -> ({ Loading() })
			Remote.Unavailable -> ({ Unavailable("Desserte indisponible", Symbols.busOutline, "Les arrêts de cette course ne sont pas connus.") })
			else -> null
		},
		state = state,
	) {
		itemsIndexed(scheduled, key = { _, call -> call.stopOrder }) { index, theoretical ->
			val isBefore = theoretical.stopOrder < (boardingOrder ?: 0)
			val isBoarding = theoretical.stopOrder == boardingOrder
			// Le retard connu à l'arrêt y vaut pour les suivants, pas pour ceux d'avant.
			val call = departure.delay.takeUnless { isBefore }?.let(theoretical::delayedBy) ?: theoretical
			val isPast = call.departure.best.instant < now.minusSeconds(60)
			Box(Modifier.alpha(if (isBefore) 0.5f else 1f).tappable { navigate(Route.Stop(call.stopRef)) }.padding(horizontal = 16.dp)) {
				CallRow(
					call,
					status = if (departure.canceled || departure.isSkipped && isBoarding) CallStatus.SKIPPED else call.callStatus,
					isFirst = index == 0, hasPrevious = index > 0, isLast = index == scheduled.lastIndex,
					isAdded = false, color = line?.let { Color(it.colors.background) } ?: palette.secondary,
					// Le temps restant avant un arrêt déjà desservi ne voudrait rien dire.
					format = if (isPast) TimeFormat.ABSOLUTE else model.settings.timeFormat, showsCode = model.settings.showStopCode, now = now,
					isBoarding = isBoarding,
				)
			}
		}
	}
}

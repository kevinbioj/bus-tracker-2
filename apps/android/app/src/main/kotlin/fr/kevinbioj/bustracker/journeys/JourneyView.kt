package fr.kevinbioj.bustracker.journeys

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.buildAnnotatedString
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.AppTab
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.attributions
import fr.kevinbioj.bustracker.catalog.rememberAttributions
import fr.kevinbioj.bustracker.catalog.vehicleTitle
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.support.retry
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.rememberNow

@Composable
fun JourneyView(id: String) {
	val model = LocalModel.current
	val state = model.live.journeys[id] ?: JourneyState()
	val journey = state.details.value
	val isMissing = state.details == Remote.Unavailable
	val line = model.catalog.line(journey?.lineId)
	val attributions = rememberAttributions(listOfNotNull(journey?.networkId))
	var explainsPosition by remember { mutableStateOf(false) }
	var showsVehicle by remember { mutableStateOf(false) }
	val now by rememberNow()
	val vehicle = journey?.vehicle
	val mission = mission(journey?.missionCode)
	// Sans véhicule connu, ce qui identifie son service : la girouette dit déjà la ligne et la destination.
	val title = if (vehicle != null) vehicleTitle(vehicle.number, vehicle.type, line) else mission
	// Le véhicule enchaîne les courses sous le même identifiant : à chacune sa desserte, et sa position dans la liste.
	val list = key(journey?.date) { rememberLazyListState() }
	val scheduled = rememberScheduledCalls(journey)
	val chips = journey?.let { vehicleChips(it, scheduled, state.alerts) { explainsPosition = true } }
	val past = journey?.pastCalls(scheduled.calls).orEmpty()
	val fling = rememberCallsHook(past.size, list, model.navigator.isFollowing)

	JourneyScreen(
		title = title,
		// Sans identifiant, le véhicule n'est pas suivi : rien de plus à en dire.
		onTitleClick = vehicle?.id?.let { { showsVehicle = true } },
		subtitle = vehicle?.let {
			buildAnnotatedString {
				append(it.designation.orEmpty())
				if (!it.designation.isNullOrEmpty() && mission.isNotEmpty()) append(" · ")
				append(mission)
			}
		},
		voitureNumber = journey?.voitureNumber,
		girouette = when {
			isMissing -> null
			// Éteinte tant que la course n'est pas chargée, pour que rien ne se décale.
			journey == null -> Girouette()
			else -> journey.girouette ?: automaticGirouette(line, journey.headsign)
		},
		network = model.catalog.network(journey?.networkId),
		line = line,
		chips = chips.orEmpty(),
		canFollow = journey != null,
		overlay = when {
			isMissing -> ({ Unavailable(string(R.string.entry_not_found), Symbols.busOutline, string(R.string.this_trip_is_no_longer_current)) })
			journey == null -> ({ Loading() })
			else -> null
		},
		state = list,
		fling = fling,
	) {
		if (journey == null) return@JourneyScreen
		val calls = past + journey.calls
		// Une course ajoutée n'est connue que depuis qu'on la suit.
		val isPartial = past.isEmpty() || journey.isAdded
		itemsIndexed(calls, key = { _, call -> call.stopOrder }) { index, call ->
			CallRow(
				CallState(
					call, line?.type, journey.isAdded, isPast = index < past.size, isCurrent = index == past.size, isLast = index == calls.lastIndex, now = now,
				),
				line, isFirst = index == 0, hasPrevious = index > 0 || isPartial && state.isPastOrigin(call),
				CallFade(index, next = past.size), Modifier.animateItem(),
			)
		}
		attributions(attributions)
	}
	ModalSheet(explainsPosition, { explainsPosition = false }) { PositionHelpView() }
	ModalSheet(showsVehicle, { showsVehicle = false }) {
		if (vehicle != null) {
			JourneyVehicleView(title, vehicle) { id ->
				showsVehicle = false
				model.navigator.open(AppTab.DATA, Route.Vehicle(id))
			}
		}
	}
}

@Composable
private fun rememberScheduledCalls(journey: Journey?): JourneyCalls {
	val date = journey?.date
	var scheduled by remember(date) { mutableStateOf(JourneyCalls()) }
	LaunchedEffect(date) {
		val stopRef = journey?.calls?.firstOrNull()?.stopRef
		if (date == null || stopRef == null) return@LaunchedEffect
		// L'horaire théorique ne change pas : une réponse suffit.
		scheduled = retry(seconds = 30) { API.fetch(date.scheduledCalls(stopRef)) }
	}
	return scheduled
}

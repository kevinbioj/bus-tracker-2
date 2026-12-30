package fr.kevinbioj.bustracker.journeys

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.AppTab
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.catalog.attributions
import fr.kevinbioj.bustracker.catalog.rememberAttributions
import fr.kevinbioj.bustracker.catalog.vehicleTitle
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.retry
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActionButton
import fr.kevinbioj.bustracker.ui.Banner
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.rememberNow
import fr.kevinbioj.bustracker.ui.tappable

/** Fiche d'un véhicule : la pop-up de la version web, sous sa girouette, avec la place d'afficher toute la desserte. */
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
	val past = journey?.pastCalls(scheduled.calls).orEmpty()
	val fling = rememberCallsHook(past.size, list, model.navigator.isFollowing)

	Screen(
		title = title,
		// Sans identifiant, le véhicule n'est pas suivi : rien de plus à en dire.
		onTitleClick = vehicle?.id?.let { { showsVehicle = true } },
		titleBadge = journey?.voitureNumber?.takeIf { model.settings.showVoitureNumber }?.let { { VoitureChip(it) } },
		subtitle = vehicle?.let {
			buildAnnotatedString {
				append(it.designation.orEmpty())
				if (!it.designation.isNullOrEmpty() && mission.isNotEmpty()) append(" · ")
				append(mission)
			}
		},
		banner = if (isMissing) null else Banner(GirouettePane) {
			// Éteinte tant que la course n'est pas chargée, pour que rien ne se décale.
			val girouette = if (journey == null) Girouette() else journey.girouette ?: automaticGirouette(line, journey.headsign)
			GirouetteView(girouette)
		},
		emblem = model.catalog.network(journey?.networkId)?.let { network -> { NetworkButton(network) { model.showNetworkOnMap(network.id) } } },
		overlay = when {
			isMissing -> ({ Unavailable(string(R.string.entry_not_found), Symbols.busOutline, string(R.string.this_trip_is_no_longer_current)) })
			journey == null -> ({ Loading() })
			else -> null
		},
		// Hors de la liste, qui s'ouvre au milieu de la desserte.
		header = journey?.let {
			{
				Column {
					Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
						VehicleLamps(it, scheduled, state.alerts) { explainsPosition = true }
					}
					Actions(line)
				}
			}
		},
		state = list,
		fling = fling,
	) {
		if (journey == null) return@Screen
		val calls = past + journey.calls
		// Une course ajoutée n'est connue que depuis qu'on la suit.
		val isPartial = past.isEmpty() || journey.isAdded
		itemsIndexed(calls, key = { _, call -> call.stopOrder }) { index, call ->
			val isPast = index < past.size
			CallRow(
				CallState(call, line?.type, journey.isAdded, isCurrent = index == past.size, isLast = index == calls.lastIndex, now = now),
				line, isFirst = index == 0, hasPrevious = index > 0 || isPartial && state.isPastOrigin(call),
				// Le temps restant avant un arrêt déjà desservi ne voudrait rien dire.
				format = if (isPast) TimeFormat.ABSOLUTE else model.settings.timeFormat,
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

/** Desserte théorique entière de la course, vide tant qu'on ne la connaît pas. */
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

internal fun mission(code: String?): AnnotatedString = buildAnnotatedString {
	code?.let { withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(it) } }
}

@Composable
internal fun NetworkButton(network: Network, onClick: () -> Unit) {
	Box(Modifier.height(44.dp).tappable(string(R.string.shows_the_whole_network_on_the_map), onClick = onClick), Alignment.CenterStart) {
		if (network.logoHref != null) NetworkLogo(network, Modifier.size(76.dp, 32.dp), Alignment.CenterStart)
		else Text(network.name, Modifier.widthIn(max = 76.dp), style = Type.bodySmall.bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
private fun Actions(line: Line?) {
	val model = LocalModel.current
	val isFollowing = model.navigator.isFollowing
	Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
		ActionButton(
			if (isFollowing) string(R.string.following) else string(R.string.follow), if (isFollowing) Symbols.following else Symbols.follow,
			Modifier.weight(1f), isFollowing, onClick = model::toggleFollow,
		)
		if (line != null) ActionButton(string(R.string.view_line), Symbols.line, Modifier.weight(1f)) { model.showOnMap(line) }
	}
}

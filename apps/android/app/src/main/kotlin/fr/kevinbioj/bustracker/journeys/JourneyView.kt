package fr.kevinbioj.bustracker.journeys

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.filter.MapFilter
import fr.kevinbioj.bustracker.fleet.vehicleTitle
import fr.kevinbioj.bustracker.realtime.JourneyState
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.ui.ActionButton
import fr.kevinbioj.bustracker.ui.Banner
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.rememberNow
import fr.kevinbioj.bustracker.ui.tappable

/** Fiche d'un véhicule : la pop-up de la version web, sous sa girouette, avec la place d'afficher toute la desserte. */
@Composable
fun JourneyView(id: String) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val state = model.live.journeys[id] ?: JourneyState()
	val journey = state.details.value
	val isMissing = state.details == Remote.Unavailable
	val line = model.catalog.line(journey?.lineId)
	var explainsPosition by remember { mutableStateOf(false) }
	val now by rememberNow(5000)
	val vehicle = journey?.vehicle
	val service = service(journey?.missionCode, journey?.voitureNumber?.takeIf { model.settings.showVoitureNumber })

	Screen(
		// Sans véhicule connu, ce qui identifie son service : la girouette dit déjà la ligne et la destination.
		title = if (vehicle != null) vehicleTitle(vehicle.number, vehicle.type, line) else service,
		subtitle = vehicle?.let {
			buildAnnotatedString {
				append(it.designation.orEmpty())
				if (!it.designation.isNullOrEmpty() && service.isNotEmpty()) append(" · ")
				append(service)
			}
		},
		banner = if (isMissing) null else Banner(GirouettePane) {
			// Éteinte tant que la course n'est pas chargée, pour que rien ne se décale.
			val girouette = if (journey == null) Girouette() else journey.girouette ?: automaticGirouette(line, journey.headsign)
			GirouetteView(girouette)
		},
		emblem = model.catalog.network(journey?.networkId)?.let { network -> { NetworkButton(network) { model.showOnMap(MapFilter(network.id)) } } },
		overlay = when {
			isMissing -> ({ Unavailable("Entrée introuvable", Symbols.busOutline, "Cette course n'est plus d'actualité.") })
			journey == null -> ({ Loading() })
			else -> null
		},
	) {
		if (journey == null) return@Screen
		item(key = "lamps") {
			Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
				VehicleLamps(journey, state.alerts) { explainsPosition = true }
			}
		}
		item(key = "actions") { Actions(line) }
		val calls = journey.calls
		itemsIndexed(calls, key = { _, call -> "call-${call.stopOrder}" }) { index, call ->
			Box(Modifier.animateItem().tappable { navigate(Route.Stop(call.stopRef)) }.padding(horizontal = 16.dp)) {
				CallRow(
					call, journey.statusOf(call), isFirst = index == 0, hasPrevious = index > 0 || state.isPastOrigin(call), isLast = index == calls.lastIndex,
					isAdded = journey.isAdded, color = line?.let { Color(it.colors.background) } ?: palette.secondary,
					isAbsolute = model.settings.absoluteTimes, now = now,
				)
			}
		}
	}
	if (explainsPosition) ModalSheet({ explainsPosition = false }) { PositionHelpView() }
}

private fun service(missionCode: String?, voitureNumber: String?): AnnotatedString = buildAnnotatedString {
	val code = SpanStyle(fontFamily = FontFamily.Monospace)
	missionCode?.let { withStyle(code) { append(it) } }
	if (missionCode != null && voitureNumber != null) append(" · ")
	voitureNumber?.let {
		append("voiture ")
		withStyle(code) { append(it) }
	}
}

@Composable
private fun NetworkButton(network: Network, onClick: () -> Unit) {
	Box(Modifier.height(44.dp).tappable("Affiche tout le réseau sur la carte", onClick = onClick), Alignment.CenterStart) {
		if (network.logoHref != null) NetworkLogo(network, Modifier.size(76.dp, 32.dp), Alignment.CenterStart)
		else Text(network.name, Modifier.widthIn(max = 76.dp), style = Type.caption.bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
private fun Actions(line: Line?) {
	val model = LocalModel.current
	Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
		ActionButton(
			if (model.isFollowing) "Suivi" else "Suivre", if (model.isFollowing) Symbols.following else Symbols.scope,
			Modifier.weight(1f), model.isFollowing, model::toggleFollow,
		)
		if (line != null) ActionButton("Voir la ligne", Symbols.line, Modifier.weight(1f)) { model.filterBy(line) }
	}
}

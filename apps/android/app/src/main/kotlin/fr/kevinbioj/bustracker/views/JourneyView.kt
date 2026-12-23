package fr.kevinbioj.bustracker.views

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.MapFilter
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.app.filter
import fr.kevinbioj.bustracker.data.Call
import fr.kevinbioj.bustracker.data.Girouette
import fr.kevinbioj.bustracker.data.Journey
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.Network
import fr.kevinbioj.bustracker.data.PositionKind
import fr.kevinbioj.bustracker.data.vehicleTitle
import fr.kevinbioj.bustracker.support.APIDate
import fr.kevinbioj.bustracker.support.countdown
import fr.kevinbioj.bustracker.support.minutesBetween
import fr.kevinbioj.bustracker.ui.ActionButton
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import java.time.Instant

/** Fiche d'un véhicule : la pop-up de la version web, sous sa girouette, avec la place d'afficher toute la desserte. */
@Composable
fun JourneyView(id: String) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val state = model.live.journeys[id]
	val journey = state?.details
	val isMissing = journey == null && state?.isMissing == true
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
		banner = if (isMissing) null else ({
			// Éteinte tant que la course n'est pas chargée, pour que rien ne se décale.
			val girouette = if (journey == null) Girouette() else journey.girouette ?: automaticGirouette(line, journey.headsign)
			GirouetteView(girouette)
		}),
		emblem = model.catalog.network(journey?.networkId)?.let { network -> { NetworkButton(network) { model.showOnMap(MapFilter(network.id)) } } },
		overlay = when {
			isMissing -> ({ Unavailable("Entrée introuvable", Symbols.bus, "Cette course n'est plus d'actualité.") })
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
		val calls = journey.calls.orEmpty()
		itemsIndexed(calls, key = { _, call -> "call-${call.stopOrder}" }) { index, call ->
			Box(Modifier.animateItem().tappable { navigate(Route.Stop(call.stopRef)) }.padding(horizontal = 16.dp)) {
				CallRow(
					call, isFirst = index == 0, hasPrevious = index > 0 || state.isPastOrigin(call), isLast = index == calls.lastIndex,
					isAdded = journey.isAdded, color = line?.background ?: palette.secondary,
					isAbsolute = model.settings.absoluteTimes, now = now,
				)
			}
		}
	}
	if (explainsPosition) ModalSheet({ explainsPosition = false }) { PositionHelpView() }
}

/** Code mission et numéro de voiture, en chasse fixe. */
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
		line?.filter?.let { filter ->
			ActionButton("Voir la ligne", Symbols.line, Modifier.weight(1f)) { model.apply(filter) }
		}
	}
}

/** Horaires à afficher pour un passage. */
private class Times(val arrival: String, val departure: String, val aimed: String, val expected: String?)

/**
 * L'heure d'arrivée n'est publiée que si elle diffère du départ ; elle ne se compare qu'à un départ de même nature,
 * théorique ou temps réel.
 */
private fun times(call: Call): Times {
	val departure = call.expectedTime ?: call.aimedTime
	val fallback = Times(departure, departure, call.aimedTime, call.expectedTime)
	val aimedArrival = call.aimedArrivalTime ?: return fallback
	if ((call.expectedArrivalTime != null) != (call.expectedTime != null)) return fallback
	val arrival = call.expectedArrivalTime ?: aimedArrival
	val arrivalDate = APIDate.parse(arrival) ?: return fallback
	val departureDate = APIDate.parse(departure) ?: return fallback
	return if (arrivalDate <= departureDate) Times(arrival, departure, aimedArrival, call.expectedArrivalTime) else fallback
}

/** Passage d'une course à un arrêt, le long d'un trait aux couleurs de la ligne. */
@Composable
fun CallRow(
	call: Call,
	isFirst: Boolean,
	/** Un arrêt précède celui-ci, affiché ou déjà desservi. */
	hasPrevious: Boolean,
	isLast: Boolean,
	isAdded: Boolean,
	color: Color,
	isAbsolute: Boolean,
	now: Instant,
) {
	val times = remember(call) { times(call) }
	val isDwelling = isFirst && !call.isSkipped && times.arrival != times.departure && run {
		val arrival = APIDate.parse(times.arrival)
		val departure = APIDate.parse(times.departure)
		arrival != null && departure != null && now in arrival..departure
	}
	val shownTime = if (isDwelling) times.departure else times.arrival
	val label = when {
		isAbsolute -> APIDate.localTime(shownTime)
		call.isSkipped -> "Supprimé"
		else -> countdown(shownTime, now, imminent = "Imminent")
	}
	val status = when {
		isDwelling -> "À quai"
		call.isSkipped -> "Arrêt non desservi"
		call.isExtra && !isAdded -> "Desserte supplémentaire"
		else -> null
	}
	// Une course ajoutée n'a que des passages supplémentaires : aucun ne mérite d'être signalé.
	val accent = if (isAdded && !call.isSkipped) palette.onTime else call.color(isRealtime = times.expected != null)
	// Le chemin déjà fait sort du fondu et s'étire jusqu'au prochain arrêt.
	val travelled by animateFloatAsState(if (hasPrevious) 1f else 0f, tween(800), label = "travelled")

	Row(
		Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).drawBehind {
			val width = 4.dp.toPx()
			val left = 8.dp.toPx() - width / 2
			val middle = size.height / 2
			if (isFirst) {
				val height = (middle + 12.dp.toPx()) * travelled
				val top = middle - height
				if (height > 0) {
					drawRect(
						Brush.verticalGradient(listOf(color.copy(alpha = 0f), color), startY = top, endY = middle),
						Offset(left, top), Size(width, height),
					)
				}
			} else {
				drawRect(color, Offset(left, 0f), Size(width, middle))
			}
			if (!isLast) drawRect(color, Offset(left, middle), Size(width, size.height - middle + 1))
		},
		Arrangement.spacedBy(12.dp),
		Alignment.CenterVertically,
	) {
		Box(Modifier.width(16.dp), Alignment.Center) {
			if (call.isSkipped) {
				Box(Modifier.size(14.dp).background(palette.cancelled, CircleShape), Alignment.Center) {
					Symbol(Symbols.close, 11.dp, Color.White)
				}
			} else {
				Box(
					Modifier.size(if (isLast) 17.dp else 14.dp)
						.background(if (call.isExtra && !isAdded) palette.extraCall else palette.background, CircleShape)
						.border(3.dp, color, CircleShape),
				)
			}
		}
		Column(Modifier.weight(1f).padding(vertical = 7.dp), Arrangement.spacedBy(1.dp)) {
			Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(
					call.stopName, Modifier.weight(1f, fill = false), if (call.isSkipped) palette.secondary else palette.label,
					style = if (isLast) Type.callout.bold else Type.callout, maxLines = 2, overflow = TextOverflow.Ellipsis,
					textDecoration = TextDecoration.LineThrough.takeIf { call.isSkipped },
				)
				call.platformName?.let { PlatformBadge(it) }
				flag(call, isLast)?.let { (symbol, description) -> Symbol(symbol, 15.dp, palette.secondary, description = description) }
			}
			if (status != null) Text(status, color = palette.secondary, style = Type.caption)
		}
		Column(horizontalAlignment = Alignment.End) {
			Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
				if (call.expectedTime != null) RealtimeMark(accent)
				Text(
					label, color = accent, style = Type.callout.bold.digits,
					textDecoration = TextDecoration.LineThrough.takeIf { call.isSkipped && isAbsolute },
				)
			}
			delay(call, times, isDwelling, isAdded)?.let { delay ->
				Text(
					if (delay > 0) "+$delay'" else "$delay'",
					color = if (delay > 0) palette.doubtful else palette.cancelled, style = Type.caption.semibold.digits,
				)
			}
		}
		Symbol(Symbols.next, 18.dp, palette.tertiary)
	}
}

/**
 * Minutes de retard, négatives en cas d'avance. À quai, c'est le départ qui compte : être arrivé avant son heure de
 * départ n'est pas une avance.
 */
private fun delay(call: Call, times: Times, isDwelling: Boolean, isAdded: Boolean): Long? {
	if (call.isSkipped || call.isExtra || isAdded) return null
	val aimed = APIDate.parse(if (isDwelling) call.aimedTime else times.aimed) ?: return null
	val expected = (if (isDwelling) call.expectedTime else times.expected)?.let(APIDate::parse) ?: return null
	return minutesBetween(aimed, expected).takeIf { it != 0L }
}

private fun flag(call: Call, isLast: Boolean): Pair<ImageVector, String>? {
	val flags = call.flags.orEmpty()
	val noPickup = "NO_PICKUP" in flags
	val noDropOff = "NO_DROP_OFF" in flags
	return when {
		!isLast && "PHONE_PICKUP" in flags -> Symbols.phone to "Montée sur réservation"
		!isLast && "DRIVER_PICKUP" in flags -> Symbols.hand to "Montée sur signe au conducteur"
		noDropOff && !noPickup -> Symbols.pickupOnly to "Montée uniquement"
		noPickup && !noDropOff -> Symbols.dropOffOnly to "Descente uniquement"
		else -> null
	}
}

@Composable
private fun PositionHelpView() {
	Screen("Détermination de la position") {
		section(items = PositionKind.entries, key = { it.name }) { kind ->
			Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
				Chip(kind.title, Symbols.antenna, kind.tone)
				Text(explanation(kind), style = Type.callout)
			}
		}
	}
}

private fun explanation(kind: PositionKind): String = when (kind) {
	PositionKind.GPS ->
		"L'opérateur de transport transmet directement la position du véhicule captée à l'aide d'une balise GPS ou d'un odomètre."
	PositionKind.ESTIMATED ->
		"La position est déterminée grâce à la réunion des horaires temps réel et du tracé de la course. La pertinence de la position " +
			"dépend fortement de la qualité des horaires temps réel ainsi que de la véracité du tracé fourni."
	PositionKind.SCHEDULED ->
		"Identique à la position estimée mais en l'absence d'horaires temps réel : la position est purement théorique et ne tient pas " +
			"compte d'une éventuelle avance ou retard de la course."
}

package fr.kevinbioj.bustracker.views

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.data.Departure
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.Settings
import fr.kevinbioj.bustracker.data.StopBoard
import fr.kevinbioj.bustracker.support.APIDate
import fr.kevinbioj.bustracker.support.countdown
import fr.kevinbioj.bustracker.ui.BarMenu
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.PlainSeparator
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Segmented
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Prochains départs, ou arrivées, d'une station ou d'un quai. */
@Composable
fun StopView(ref: String) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val isArrivals = model.live.boardKey(ref).arrivals
	val (board, hasFailed) = model.live.board(ref)
	val known = model.live.describedBy(ref)
	val now by rememberNow(5000)

	Screen(
		title = known?.stopPoint?.name ?: known?.stop?.name.orEmpty(),
		subtitle = if (isArrivals) "Prochaines arrivées" else "Prochains départs",
	) {
		item(key = "header") { StopHeader(ref, known, isArrivals) }
		if (board != null) {
			departures(model, navigate, board.departures, now, isArrivals, onPlatform = board.stopPoint != null)
			if (board.departures.isEmpty()) {
				message(if (isArrivals) "Aucune arrivée dans les deux prochaines heures." else "Aucun passage dans les deux prochaines heures.")
			}
		} else if (hasFailed) {
			message("Les prochains passages de cet arrêt sont indisponibles.")
		} else {
			item { Loading() }
		}
	}
}

/** Rien ne s'affiche ici pour la plupart des arrêts : une ligne vide laisserait un trou sous le titre. */
@Composable
private fun StopHeader(ref: String, board: StopBoard?, isArrivals: Boolean) {
	val model = LocalModel.current
	val code = board?.takeIf { model.settings.showStopCode }?.let(::stopCode)
	val alerts = model.live.stopAlerts[ref].orEmpty()
	val platform = board?.stopPoint?.platformCode
	val showsWheelchair = model.settings.showWheelchair && board != null
	Column(Modifier.padding(horizontal = 16.dp)) {
		if (platform != null || code != null || alerts.isNotEmpty() || showsWheelchair) {
			Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
				if (platform != null) PlatformBadge(platform)
				if (code != null) Text(code, style = Type.caption.copy(fontFamily = FontFamily.Monospace))
				if (showsWheelchair) WheelchairChip(board)
				AlertsButton("Perturbations à l'arrêt", alerts)
			}
		}
		if (board?.stop?.arrivals == true) {
			Segmented(listOf(false to "Départs", true to "Arrivées"), isArrivals, Modifier.padding(vertical = 8.dp)) { model.live.showArrivals(ref, it) }
		}
	}
}

private fun points(board: StopBoard) = board.stopPoint?.let(::listOf) ?: board.stop.stopPoints

private fun stopCode(board: StopBoard): String? = points(board).map { it.code }.distinct().singleOrNull()

@Composable
private fun WheelchairChip(board: StopBoard) {
	when (points(board).map { it.wheelchairBoarding }.distinct().singleOrNull()) {
		true -> Chip("Accessible", Symbols.wheelchair, Tone.SKY)
		false -> Chip("Non accessible", Symbols.wheelchair, Tone.RED)
		null -> Chip("Inconnu", Symbols.wheelchair)
	}
}

private fun LazyListScope.departures(
	model: AppModel,
	navigate: (Route) -> Unit,
	departures: List<Departure>,
	now: Instant,
	isArrivals: Boolean = false,
	onPlatform: Boolean = false,
	showsStop: Boolean = false,
) {
	// Sans sa ligne, un passage n'aurait qu'un « ? » pour pictogramme.
	val rows = departures.mapNotNull { departure -> model.catalog.line(departure.lineId)?.let { departure to it } }
	items(rows.size) { index ->
		val (departure, line) = rows[index]
		val journeyId = departure.journeyId?.takeIf { departure.tracked }
		Column(if (journeyId != null) Modifier.tappable("Localise le véhicule sur la carte") { navigate(Route.Journey(journeyId)) } else Modifier) {
			PlainSeparator(54.dp)
			DepartureRow(departure, line, now, isArrivals, onPlatform, showsStop, journeyId != null, model.settings)
			if (index == rows.lastIndex) PlainSeparator(54.dp)
		}
	}
}

@Composable
private fun DepartureRow(
	departure: Departure,
	line: Line,
	now: Instant,
	isArrivals: Boolean,
	onPlatform: Boolean,
	showsStop: Boolean,
	isTracked: Boolean,
	settings: Settings,
) {
	val isSkipped = departure.isSkipped
	val isDoubtful = !isSkipped && departure.potentiallyCanceled
	val isTemporary = !isSkipped && !isDoubtful && departure.temporary
	val isRealtime = departure.expectedTime != null || isSkipped && departure.realtime
	val accent = if (isDoubtful) palette.doubtful else departure.color(isRealtime)
	val time = departure.expectedTime ?: departure.aimedTime
	val label = if (settings.absoluteTimes) APIDate.localTime(time) else countdown(time, now, imminent = "< 1 min")
	val note = when {
		isSkipped -> if (departure.canceled) "Course supprimée" else "Arrêt non desservi"
		isDoubtful -> "Potentiellement supprimée"
		isTemporary -> if (departure.relocated && !onPlatform) "Arrêt déplacé" else "Arrêt provisoire"
		else -> null
	}
	val aimedTime = departure.expectedTime?.let { expected ->
		APIDate.localTime(departure.aimedTime).takeIf { it != APIDate.localTime(expected) }
	}
	val subtitle = listOfNotNull(
		departure.stopAreaName.takeIf { showsStop },
		departure.distance?.takeIf { showsStop }?.let(::distanceLabel),
		departure.journeyNumber,
		departure.vehicleNumber?.takeIf { settings.showVehicleNumber }?.let { "n°$it" },
		departure.voitureNumber.takeIf { settings.showVoitureNumber },
	).joinToString(" · ")

	Row(
		Modifier.fillMaxWidth().defaultMinSize(minHeight = 50.dp).padding(horizontal = 16.dp, vertical = 5.dp),
		Arrangement.spacedBy(9.dp),
		Alignment.CenterVertically,
	) {
		LineBadge(line, 30.dp, 76.dp)
		Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
			departure.missionCode?.let {
				Text(it, color = palette.secondary, style = Type.caption2.bold.copy(fontFamily = FontFamily.Monospace))
			}
			Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(
					departure.originName?.takeIf { isArrivals } ?: departure.destination ?: departure.stopName,
					Modifier.weight(1f, fill = false), style = Type.subheadline, maxLines = 2, overflow = TextOverflow.Ellipsis,
				)
				if (departure.onDemand == "PHONE") Symbol(Symbols.phone, 13.dp, palette.secondary)
				if (departure.onDemand == "DRIVER") Symbol(Symbols.hand, 13.dp, palette.secondary)
				departure.wheelchairAccessible?.takeIf { settings.showWheelchair }?.let {
					Symbol(Symbols.wheelchair, 14.dp, if (it) palette.blue else palette.cancelled)
				}
			}
			if (subtitle.isNotEmpty()) {
				Text(subtitle, color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		departure.platformName?.let { PlatformBadge(it) }
		Column(horizontalAlignment = Alignment.End) {
			Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
				if (isRealtime) RealtimeMark(accent)
				Text(label, color = accent, style = Type.subheadline.bold.digits, textDecoration = TextDecoration.LineThrough.takeIf { isSkipped })
			}
			if (note != null) {
				Text(note, color = accent, style = Type.caption2.semibold)
			} else if (aimedTime != null) {
				Text(aimedTime, color = accent.copy(alpha = 0.55f), style = Type.caption2.digits, textDecoration = TextDecoration.LineThrough)
			}
		}
		Symbol(Symbols.locate, 14.dp, palette.tertiary, Modifier.alpha(if (isTracked) 1f else 0f))
	}
}

private fun distanceLabel(meters: Double): String =
	if (meters >= 1000) String.format(Locale.US, "%.1f km", meters / 1000) else "${(meters / 10).roundToInt() * 10} m"

@Composable
fun NearbyView() {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val nearby = model.live.nearby
	val scope = rememberCoroutineScope()
	val now by rememberNow(5000)
	var isAroundUser by remember { mutableStateOf(true) }

	suspend fun search(aroundUser: Boolean) {
		val userPosition = if (aroundUser && model.location.authorize()) model.location.coordinate() else null
		isAroundUser = userPosition != null
		model.live.searchNearby(userPosition ?: model.map.camera.visibleCenter())
		if (userPosition != null) model.map.camera.center(userPosition, 15.5)
	}
	LaunchedEffect(Unit) { search(aroundUser = true) }
	DisposableEffect(Unit) { onDispose { model.live.searchNearby(null) } }

	Screen(
		title = "Départs à proximité",
		subtitle = if (isAroundUser) "Autour de moi" else "Autour du centre de la carte",
		leading = {
			BarMenu("Point de départ", Symbols.scope) { close ->
				MenuItem("Autour de moi", Symbols.location) {
					close()
					scope.launch { search(aroundUser = true) }
				}
				MenuItem("Autour du centre de la carte", Symbols.viewfinder) {
					close()
					scope.launch { search(aroundUser = false) }
				}
			}
		},
	) {
		val departures = nearby?.departures
		if (departures != null) {
			if (departures.isEmpty()) message("Aucun départ atteignable à pied dans les deux prochaines heures.")
			departures(model, navigate, departures, now, showsStop = true)
		} else if (nearby?.hasFailed == true) {
			message("Les départs à proximité sont indisponibles.")
		} else {
			item {
				Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
					Loading()
					Text("Recherche des départs à proximité…", color = palette.secondary, style = Type.subheadline)
				}
			}
		}
	}
}

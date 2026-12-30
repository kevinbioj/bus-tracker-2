package fr.kevinbioj.bustracker.journeys

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.alerts.AlertsButton
import fr.kevinbioj.bustracker.alerts.ServiceAlert
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.NetworkNotes
import fr.kevinbioj.bustracker.catalog.NotesButton
import fr.kevinbioj.bustracker.catalog.rememberNotes
import fr.kevinbioj.bustracker.settings.Settings
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.format
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.support.tick
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Tone
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.rememberNow
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import java.time.Duration
import kotlinx.coroutines.delay

private class Lamp(
	val id: String,
	val symbol: ImageVector,
	val label: String,
	val tone: Tone,
	val opticalOffset: Dp = 0.dp,
	val open: (() -> Unit)? = null,
)

/**
 * Caractéristiques de la course, en voyants de tableau de bord : tout tient sur une ligne, sans défiler. Toucher un
 * voyant le déplie, le temps de lire ce qu'il signifie.
 */
@Composable
fun VehicleLamps(journey: Journey, scheduled: JourneyCalls, alerts: List<ServiceAlert>, explainPosition: () -> Unit) {
	val model = LocalModel.current
	val expanded = rememberExpandedLamp()

	LampRow {
		PositionLamp(journey, model.settings.recordedTimeFormat, isCompact = expanded.value != null, explainPosition)
		LampViews(fareLamps(scheduled, model.catalog.line(journey.lineId)) + vehicleLamps(journey) + serviceLamps(journey.wheelchairAccessible, journey.bikesAllowed, model.settings), expanded)
		InfoLamps(alerts, rememberNotes(listOf(journey.networkId)))
	}
}

@Composable
fun ScheduledLamps(departure: Departure, scheduled: JourneyCalls, boardingOrder: Int?, alerts: List<ServiceAlert>, networkIds: List<Int>) {
	val notes = rememberNotes(networkIds)
	val model = LocalModel.current
	val lamps = fareLamps(scheduled, model.catalog.line(departure.lineId), boardingOrder) +
		serviceLamps(departure.wheelchairAccessible, departure.bikesAllowed, model.settings)
	if (lamps.isEmpty() && alerts.isEmpty() && notes.isEmpty) return
	val expanded = rememberExpandedLamp()
	Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
		LampRow {
			LampViews(lamps, expanded)
			InfoLamps(alerts, notes)
		}
	}
}

@Composable
private fun InfoLamps(alerts: List<ServiceAlert>, notes: NetworkNotes) {
	AlertsButton(string(R.string.disruptions_on_this_trip), alerts) { open ->
		val count = alerts.size
		LampBox(Tone.AMBER, string(R.string.service_alerts_count, count), padding = if (count > 1) 8.dp else 0.dp, spacing = 3.dp, onClick = open) {
			Symbol(Symbols.warning, 16.dp, Tone.AMBER.content)
			if (count > 1) Text("$count", color = Tone.AMBER.content, style = Type.labelLarge.bold)
		}
	}
	NotesButton(notes) { open ->
		LampBox(Tone.BRANDING, string(R.string.network_notes), padding = 0.dp, onClick = open) { Symbol(Symbols.info, 19.dp, Tone.BRANDING.content) }
	}
}

@Composable
private fun rememberExpandedLamp(): MutableState<String?> {
	val view = LocalView.current
	val expanded = remember { mutableStateOf<String?>(null) }
	LaunchedEffect(expanded.value) {
		if (expanded.value == null) return@LaunchedEffect
		view.tick()
		delay(3000)
		expanded.value = null
	}
	return expanded
}

@Composable
private fun LampRow(content: @Composable RowScope.() -> Unit) {
	Row(Modifier.fillMaxWidth().height(30.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically, content)
}

@Composable
private fun LampViews(lamps: List<Lamp>, expanded: MutableState<String?>) {
	for (lamp in lamps) {
		key(lamp.id) {
			LampView(lamp, expanded.value == lamp.id) {
				if (expanded.value == lamp.id) lamp.open?.invoke()
				expanded.value = if (expanded.value == lamp.id) null else lamp.id
			}
		}
	}
}

@Composable
private fun LampBox(tone: Tone, description: String, padding: Dp, spacing: Dp = 0.dp, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
	Row(
		Modifier.clip(CircleShape).tappable(onClick = onClick).defaultMinSize(28.dp, 28.dp).background(tone.fill)
			.padding(horizontal = padding).semantics { contentDescription = description },
		Arrangement.spacedBy(spacing, Alignment.CenterHorizontally),
		Alignment.CenterVertically,
		content,
	)
}

@Composable
private fun LampView(lamp: Lamp, isExpanded: Boolean, onClick: () -> Unit) {
	LampBox(lamp.tone, lamp.label, padding = if (isExpanded) 10.dp else 0.dp, onClick = onClick) {
		Symbol(lamp.symbol, 17.dp, lamp.tone.content, Modifier.offset(x = lamp.opticalOffset))
		AnimatedVisibility(isExpanded, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Text(lamp.label, Modifier.padding(start = 5.dp), lamp.tone.content, style = Type.labelLarge.semibold, maxLines = 1)
				if (lamp.open != null) Symbol(Symbols.next, 16.dp, lamp.tone.content)
			}
		}
	}
}

@Composable
private fun fareLamps(scheduled: JourneyCalls, line: Line?, boardingOrder: Int? = null): List<Lamp> {
	val fares = scheduled.fares ?: return emptyList()
	val range = fares.range(boardingOrder) ?: return emptyList()
	var isPresented by remember { mutableStateOf(false) }
	ModalSheet(isPresented, { isPresented = false }) { JourneyFaresView(fares, scheduled.calls, line) }
	return listOf(
		Lamp("fares", if (range.currency == "EUR") Symbols.euro else Symbols.ticket, range.label, Tone.GREEN, opticalOffset = (-0.5).dp) {
			isPresented = true
		},
	)
}

private fun vehicleLamps(journey: Journey): List<Lamp> = buildList {
	when (journey.vehicle?.airConditioning) {
		"PRESENT" -> add(Lamp("air", Symbols.snowflake, string(R.string.air_conditioned), Tone.SKY))
		"OUT_OF_SERVICE" -> add(Lamp("air", Symbols.snowflakeSlash, string(R.string.air_conditioning_out_of_service), Tone.ORANGE))
		"ABSENT" -> add(Lamp("air", Symbols.snowflakeSlash, string(R.string.no_air_conditioning), Tone.NEUTRAL))
	}
	when (journey.occupancy) {
		"LOW" -> add(Lamp("occupancy", Symbols.person, string(R.string.low_occupancy), Tone.GREEN))
		"MEDIUM" -> add(Lamp("occupancy", Symbols.people, string(R.string.medium_occupancy), Tone.ORANGE))
		"HIGH" -> add(Lamp("occupancy", Symbols.crowd, string(R.string.high_occupancy), Tone.RED))
		"NO_PASSENGERS" -> add(Lamp("occupancy", Symbols.forbidden, string(R.string.not_taking_passengers), Tone.RED))
	}
}

private fun serviceLamps(wheelchairAccessible: Boolean?, bikesAllowed: Boolean?, settings: Settings): List<Lamp> = buildList {
	if (settings.showWheelchair) {
		val label = when (wheelchairAccessible) {
			true -> string(R.string.wheelchair_accessible)
			false -> string(R.string.not_wheelchair_accessible)
			null -> string(R.string.wheelchair_access_unknown)
		}
		add(Lamp("wheelchair", Symbols.wheelchair, label, Tone.of(wheelchairAccessible)))
	}
	if (settings.showBikes) {
		val label = when (bikesAllowed) {
			true -> string(R.string.bikes_allowed)
			false -> string(R.string.bikes_not_allowed)
			null -> string(R.string.bikes_unknown)
		}
		add(Lamp("bikes", Symbols.bike, label, Tone.of(bikesAllowed)))
	}
}

@Composable
private fun PositionLamp(journey: Journey, format: TimeFormat, isCompact: Boolean, onClick: () -> Unit) {
	val now by rememberNow(seconds = 1)
	val kind = journey.positionKind
	val date = journey.position.recordedAt.instant
	val isAbsolute = format.isAbsolute(date, now)
	val seconds = Duration.between(date, now).seconds.coerceAtLeast(0)
	val age = when {
		isAbsolute -> date.format("HH:mm:ss")
		seconds < 60 -> "$seconds s"
		seconds < 3600 -> "${seconds / 60} min"
		else -> "${seconds / 3600} h"
	}
	val bounce = remember { Animatable(1f) }
	LaunchedEffect(date) {
		bounce.animateTo(
			1f,
			keyframes {
				durationMillis = 450
				1.3f at 150
				0.92f at 300
			},
		)
	}
	LampBox(
		kind.tone, string(if (isAbsolute) R.string.position_recorded_at else R.string.position_recorded_ago, kind.title, age), padding = if (isCompact) 0.dp else 10.dp,
		spacing = 5.dp, onClick = onClick,
	) {
		Symbol(Symbols.antenna, 16.dp, kind.tone.content, Modifier.scale(bounce.value))
		if (!isCompact) {
			Text(kind.label, color = kind.tone.content, style = Type.labelLarge.bold, maxLines = 1)
			Text(age, color = kind.tone.content.copy(alpha = 0.85f), style = Type.labelLarge.copy(fontWeight = FontWeight.Medium).digits, maxLines = 1)
		}
	}
}

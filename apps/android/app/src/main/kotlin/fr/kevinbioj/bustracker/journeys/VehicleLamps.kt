package fr.kevinbioj.bustracker.journeys

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.alerts.ServiceAlert
import fr.kevinbioj.bustracker.alerts.alertsChip
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.notesChip
import fr.kevinbioj.bustracker.catalog.rememberNotes
import fr.kevinbioj.bustracker.settings.Settings
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.format
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ChipBox
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.RowChip
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Tone
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.foldingChip
import fr.kevinbioj.bustracker.ui.rememberNow
import java.time.Duration

@Composable
fun vehicleChips(journey: Journey, scheduled: JourneyCalls, alerts: List<ServiceAlert>, explainPosition: () -> Unit): List<RowChip> {
	val model = LocalModel.current
	val format = model.settings.recordedTimeFormat
	val position = RowChip("position", RowChip.Folding.WHEN_ANOTHER_EXPANDS) { state ->
		PositionLamp(journey, format, state.isFolded, reservesWidth = state.isMeasured, explainPosition)
	}
	val lamps = fareLamps(scheduled, model.catalog.line(journey.lineId), boardingOrder = null) + vehicleLamps(journey) +
		serviceLamps(journey.wheelchairAccessible, journey.bikesAllowed, model.settings)
	return listOf(position) + journeyChips(lamps, alerts, listOf(journey.networkId))
}

@Composable
fun scheduledChips(
	departure: Departure, scheduled: JourneyCalls, boardingOrder: Int?, alerts: List<ServiceAlert>, networkIds: List<Int>,
): List<RowChip> {
	val model = LocalModel.current
	val lamps = fareLamps(scheduled, model.catalog.line(departure.lineId), boardingOrder) +
		serviceLamps(departure.wheelchairAccessible, departure.bikesAllowed, model.settings)
	return journeyChips(lamps, alerts, networkIds)
}

@Composable
private fun journeyChips(lamps: List<RowChip>, alerts: List<ServiceAlert>, networkIds: List<Int>): List<RowChip> =
	lamps + listOfNotNull(alertsChip(string(R.string.disruptions_on_this_trip), alerts), notesChip(rememberNotes(networkIds)))

@Composable
private fun fareLamps(scheduled: JourneyCalls, line: Line?, boardingOrder: Int?): List<RowChip> {
	val fares = scheduled.fares ?: return emptyList()
	val range = fares.range(boardingOrder) ?: return emptyList()
	var isPresented by remember { mutableStateOf(false) }
	ModalSheet(isPresented, { isPresented = false }) { JourneyFaresView(fares, scheduled.calls, line) }
	return listOf(
		foldingChip("fares", if (range.currency == "EUR") Symbols.euro else Symbols.ticket, range.label, Tone.GREEN, opticalOffset = (-0.5).dp) {
			isPresented = true
		},
	)
}

private fun vehicleLamps(journey: Journey): List<RowChip> = buildList {
	when (journey.vehicle?.airConditioning) {
		AirConditioning.PRESENT -> add(foldingChip("air", Symbols.snowflake, string(R.string.air_conditioned), Tone.SKY))
		AirConditioning.OUT_OF_SERVICE -> add(foldingChip("air", Symbols.snowflakeSlash, string(R.string.air_conditioning_out_of_service), Tone.ORANGE))
		AirConditioning.ABSENT -> add(foldingChip("air", Symbols.snowflakeSlash, string(R.string.no_air_conditioning), Tone.NEUTRAL))
		null -> {}
	}
	when (journey.occupancy) {
		Occupancy.LOW -> add(foldingChip("occupancy", Symbols.person, string(R.string.low_occupancy), Tone.GREEN))
		Occupancy.MEDIUM -> add(foldingChip("occupancy", Symbols.people, string(R.string.medium_occupancy), Tone.ORANGE))
		Occupancy.HIGH -> add(foldingChip("occupancy", Symbols.crowd, string(R.string.high_occupancy), Tone.RED))
		Occupancy.NO_PASSENGERS -> add(foldingChip("occupancy", Symbols.forbidden, string(R.string.not_taking_passengers), Tone.RED))
		null -> {}
	}
}

private fun serviceLamps(wheelchairAccessible: Boolean?, bikesAllowed: Boolean?, settings: Settings): List<RowChip> = buildList {
	if (settings.showWheelchair) {
		val label = when (wheelchairAccessible) {
			true -> string(R.string.wheelchair_accessible)
			false -> string(R.string.not_wheelchair_accessible)
			null -> string(R.string.wheelchair_access_unknown)
		}
		add(foldingChip("wheelchair", Symbols.wheelchair, label, Tone.of(wheelchairAccessible)))
	}
	if (settings.showBikes) {
		val label = when (bikesAllowed) {
			true -> string(R.string.bikes_allowed)
			false -> string(R.string.bikes_not_allowed)
			null -> string(R.string.bikes_unknown)
		}
		add(foldingChip("bikes", Symbols.bike, label, Tone.of(bikesAllowed)))
	}
}

@Composable
private fun PositionLamp(journey: Journey, format: TimeFormat, isFolded: Boolean, reservesWidth: Boolean, onClick: () -> Unit) {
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
	ChipBox(
		kind.tone, string(if (isAbsolute) R.string.position_recorded_at else R.string.position_recorded_ago, kind.title, age), padding = if (isFolded) 0.dp else 10.dp,
		spacing = 5.dp, onClick = onClick,
	) {
		Symbol(Symbols.antenna, 16.dp, kind.tone.content, Modifier.scale(bounce.value))
		if (!isFolded) {
			Text(kind.label, color = kind.tone.content, style = Type.labelLarge.bold, maxLines = 1)
			Text(if (!reservesWidth) age else if (isAbsolute) "00:00:00" else "00 min", color = kind.tone.content.copy(alpha = 0.85f), style = Type.labelLarge.copy(fontWeight = FontWeight.Medium).digits, maxLines = 1)
		}
	}
}

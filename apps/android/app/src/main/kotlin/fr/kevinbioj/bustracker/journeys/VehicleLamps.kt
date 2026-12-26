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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.alerts.AlertsButton
import fr.kevinbioj.bustracker.alerts.ServiceAlert
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.fleet.NotesButton
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.format
import fr.kevinbioj.bustracker.support.tick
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

private class Lamp(val id: String, val symbol: ImageVector, val label: String, val tone: Tone)

/**
 * Caractéristiques de la course, en voyants de tableau de bord : tout tient sur une ligne, sans défiler. Toucher un
 * voyant le déplie, le temps de lire ce qu'il signifie.
 */
@Composable
fun VehicleLamps(journey: Journey, alerts: List<ServiceAlert>, explainPosition: () -> Unit) {
	val model = LocalModel.current
	val view = LocalView.current
	var expanded by remember { mutableStateOf<String?>(null) }
	LaunchedEffect(journey.networkId) { model.catalog.loadNotes(journey.networkId) }
	LaunchedEffect(expanded) {
		if (expanded == null) return@LaunchedEffect
		view.tick()
		delay(3000)
		expanded = null
	}

	Row(Modifier.fillMaxWidth().height(30.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
		PositionLamp(journey, model.settings.recordedTimeFormat, isCompact = expanded != null, explainPosition)
		for (lamp in lamps(journey, model.settings.showWheelchair, model.settings.showBikes)) {
			key(lamp.id) { LampView(lamp, expanded == lamp.id) { expanded = if (expanded == lamp.id) null else lamp.id } }
		}
		AlertsButton("Perturbations sur la course", alerts) { open ->
			val count = alerts.size
			LampBox(Tone.AMBER, "Info trafic ($count)", padding = if (count > 1) 8.dp else 0.dp, spacing = 3.dp, onClick = open) {
				Symbol(Symbols.warning, 16.dp, Tone.AMBER.content)
				if (count > 1) Text("$count", color = Tone.AMBER.content, style = Type.footnote.bold)
			}
		}
		NotesButton(listOf(journey.networkId)) { open ->
			LampBox(Tone.BRANDING, "Notes du réseau", padding = 0.dp, onClick = open) { Symbol(Symbols.info, 19.dp, Tone.BRANDING.content) }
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
		Symbol(lamp.symbol, 17.dp, lamp.tone.content)
		AnimatedVisibility(isExpanded, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
			Text(lamp.label, Modifier.padding(start = 5.dp), lamp.tone.content, style = Type.footnote.semibold, maxLines = 1)
		}
	}
}

private fun lamps(journey: Journey, showsWheelchair: Boolean, showsBikes: Boolean): List<Lamp> = buildList {
	when (journey.vehicle?.airConditioning) {
		"PRESENT" -> add(Lamp("air", Symbols.snowflake, "Climatisé", Tone.SKY))
		"OUT_OF_SERVICE" -> add(Lamp("air", Symbols.snowflakeSlash, "Climatisation hors-service", Tone.ORANGE))
		"ABSENT" -> add(Lamp("air", Symbols.snowflakeSlash, "Climatisation absente", Tone.NEUTRAL))
	}
	when (journey.occupancy) {
		"LOW" -> add(Lamp("occupancy", Symbols.person, "Faible affluence", Tone.GREEN))
		"MEDIUM" -> add(Lamp("occupancy", Symbols.people, "Affluence moyenne", Tone.ORANGE))
		"HIGH" -> add(Lamp("occupancy", Symbols.crowd, "Forte affluence", Tone.RED))
		"NO_PASSENGERS" -> add(Lamp("occupancy", Symbols.forbidden, "Ne prend pas de voyageur", Tone.RED))
	}
	fun tone(value: Boolean?) = when (value) {
		true -> Tone.SKY
		false -> Tone.RED
		null -> Tone.NEUTRAL
	}
	if (showsWheelchair) {
		val label = when (journey.wheelchairAccessible) {
			true -> "Accessible PMR"
			false -> "Non accessible PMR"
			null -> "Accès PMR inconnu"
		}
		add(Lamp("wheelchair", Symbols.wheelchair, label, tone(journey.wheelchairAccessible)))
	}
	if (showsBikes) {
		val label = when (journey.bikesAllowed) {
			true -> "Vélos acceptés"
			false -> "Vélos non acceptés"
			null -> "Vélos : inconnu"
		}
		add(Lamp("bikes", Symbols.bike, label, tone(journey.bikesAllowed)))
	}
}

@Composable
private fun PositionLamp(journey: Journey, format: TimeFormat, isCompact: Boolean, onClick: () -> Unit) {
	val now by rememberNow(1000)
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
		kind.tone, "${kind.title}, relevée ${if (isAbsolute) "à" else "il y a"} $age", padding = if (isCompact) 0.dp else 10.dp,
		spacing = 5.dp, onClick = onClick,
	) {
		Symbol(Symbols.antenna, 16.dp, kind.tone.content, Modifier.scale(bounce.value))
		if (!isCompact) {
			Text(kind.label, color = kind.tone.content, style = Type.footnote.bold, maxLines = 1)
			Text(age, color = kind.tone.content.copy(alpha = 0.85f), style = Type.footnote.copy(fontWeight = FontWeight.Medium).digits, maxLines = 1)
		}
	}
}

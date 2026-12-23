package fr.kevinbioj.bustracker.views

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.MapFilter
import fr.kevinbioj.bustracker.data.Journey
import fr.kevinbioj.bustracker.data.Network
import fr.kevinbioj.bustracker.data.ServiceAlert
import fr.kevinbioj.bustracker.support.APIDate
import fr.kevinbioj.bustracker.support.tick
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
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
	LaunchedEffect(expanded) {
		if (expanded == null) return@LaunchedEffect
		view.tick()
		delay(3000)
		expanded = null
	}

	Row(Modifier.fillMaxWidth().height(30.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
		val network = model.catalog.network(journey.networkId)
		AnimatedVisibility(expanded == null && network != null, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
			if (network != null) NetworkButton(network) {
				model.showOnMap(MapFilter(network.id))
			}
		}
		Spacer(Modifier.weight(1f))
		for (lamp in lamps(journey, model.settings.showWheelchair, model.settings.showBikes)) {
			key(lamp.id) { LampView(lamp, expanded == lamp.id) { expanded = if (expanded == lamp.id) null else lamp.id } }
		}
		AlertsButton("Perturbations sur la course", alerts, isCompact = true)
		PositionLamp(journey, model.settings.absoluteRecordedTime, isCompact = expanded != null, explainPosition)
	}
}

@Composable
private fun NetworkButton(network: Network, onClick: () -> Unit) {
	Box(Modifier.tappable("Affiche tout le réseau sur la carte", onClick = onClick), Alignment.CenterStart) {
		if (network.logoHref != null) NetworkLogo(network, Modifier.size(84.dp, 26.dp), Alignment.CenterStart)
		else Text(network.name, Modifier.widthIn(max = 130.dp), style = Type.footnote.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
private fun LampView(lamp: Lamp, isExpanded: Boolean, onClick: () -> Unit) {
	Row(
		Modifier.clip(CircleShape).tappable(onClick = onClick).defaultMinSize(28.dp, 28.dp).background(lamp.tone.fill)
			.padding(horizontal = if (isExpanded) 10.dp else 0.dp).semantics { contentDescription = lamp.label },
		Arrangement.Center,
		Alignment.CenterVertically,
	) {
		Symbol(lamp.symbol, 17.dp, lamp.tone.content)
		AnimatedVisibility(isExpanded, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
			Text(lamp.label, Modifier.padding(start = 5.dp), lamp.tone.content, style = Type.footnote.semibold, maxLines = 1)
		}
	}
}

private fun lamps(journey: Journey, showsWheelchair: Boolean, showsBikes: Boolean): List<Lamp> = buildList {
	when (journey.vehicle?.airConditioning) {
		"PRESENT" -> add(Lamp("air", Symbols.snowflake, "Climatisé", Tone.SKY))
		"OUT_OF_SERVICE" -> add(Lamp("air", Symbols.snowflake, "Climatisation hors-service", Tone.ORANGE))
		"ABSENT" -> add(Lamp("air", Symbols.snowflake, "Climatisation absente", Tone.NEUTRAL))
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

/** Nature et âge de la position réunis ; l'antenne s'anime à chaque nouveau relevé. */
@Composable
private fun PositionLamp(journey: Journey, isAbsolute: Boolean, isCompact: Boolean, onClick: () -> Unit) {
	val now by rememberNow(1000)
	val label = journey.positionKind.label
	val date = remember(journey.position.recordedAt) { APIDate.parse(journey.position.recordedAt) }
	val seconds = date?.let { Duration.between(it, now).seconds.coerceAtLeast(0) }
	val age = when {
		seconds == null -> "—"
		isAbsolute -> APIDate.format(date, "HH:mm:ss")
		seconds < 60 -> "$seconds s"
		seconds < 3600 -> "${seconds / 60} min"
		else -> "${seconds / 3600} h"
	}
	val bounce = remember { Animatable(1f) }
	LaunchedEffect(journey.position.recordedAt) {
		bounce.animateTo(
			1f,
			keyframes {
				durationMillis = 450
				1.3f at 150
				0.92f at 300
			},
		)
	}
	Row(
		Modifier.clip(CircleShape).tappable(onClick = onClick).defaultMinSize(28.dp, 28.dp).background(journey.positionKind.tone.fill)
			.padding(horizontal = if (isCompact) 0.dp else 10.dp)
			.semantics { contentDescription = "Position $label, relevée il y a $age" },
		Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
		Alignment.CenterVertically,
	) {
		Symbol(Symbols.antenna, 16.dp, Color.White, Modifier.scale(bounce.value))
		if (!isCompact) {
			Text(label, color = Color.White, style = Type.footnote.bold, maxLines = 1)
			Text(age, color = Color.White.copy(alpha = 0.85f), style = Type.footnote.copy(fontWeight = FontWeight.Medium).digits, maxLines = 1)
		}
	}
}

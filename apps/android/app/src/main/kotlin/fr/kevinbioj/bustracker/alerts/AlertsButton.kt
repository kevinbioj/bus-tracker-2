package fr.kevinbioj.bustracker.alerts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.support.day
import fr.kevinbioj.bustracker.support.plainText
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Chip
import fr.kevinbioj.bustracker.ui.ChipBox
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.RowChip
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Tone
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.rememberRemoteImage
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import java.time.Instant

fun alertsChip(title: String, alerts: List<ServiceAlert>): RowChip? =
	if (alerts.isEmpty()) null else RowChip("alerts", RowChip.Folding.NEVER) { AlertsButton(title, alerts) }

@Composable
fun AlertsButton(title: String, alerts: List<ServiceAlert>) {
	var isPresented by remember { mutableStateOf(false) }
	ChipBox(Tone.AMBER, string(R.string.service_alerts_count, alerts.size), padding = 8.dp, spacing = 3.dp, onClick = { isPresented = true }) {
		Symbol(Symbols.warning, 16.dp, Tone.AMBER.content)
		Text("${alerts.size}", color = Tone.AMBER.content, style = Type.labelLarge.bold)
	}
	ModalSheet(isPresented, { isPresented = false }) { AlertsScreen(title, alerts) }
}

@Composable
private fun AlertsScreen(title: String, alerts: List<ServiceAlert>) {
	var expanded by remember { mutableStateOf(if (alerts.size == 1) setOf(alerts[0].id) else emptySet()) }
	Screen(title) {
		section(items = alerts, key = { it.id }) { alert ->
			AlertRow(alert, alert.id in expanded) {
				expanded = if (alert.id in expanded) expanded - alert.id else expanded + alert.id
			}
		}
	}
}

@Composable
private fun AlertRow(alert: ServiceAlert, isExpanded: Boolean, toggle: () -> Unit) {
	val (label, tone) = effect(alert)
	val now = remember { Instant.now() }
	Column(Modifier.fillMaxWidth().tappable(onClick = toggle).padding(16.dp)) {
		Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
			Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
					Chip(label, tone = tone)
					alert.period(now)?.let { label(it, now) }?.let { Text(it, color = scheme.onSurfaceVariant, style = Type.bodySmall) }
				}
				Text(alert.header.localized ?: label, style = Type.bodyMedium.semibold)
			}
			Symbol(if (isExpanded) Symbols.collapse else Symbols.expand, 24.dp, scheme.onSurfaceVariant)
		}
		AnimatedVisibility(isExpanded) {
			Column(Modifier.padding(top = 6.dp), Arrangement.spacedBy(12.dp)) {
				val description = alert.description.localized
				if (description != null && description != alert.header.localized) Text(description.plainText(), style = Type.bodyLarge)
				alert.imageHref?.let { AlertImage(it, alert.imageAlternativeText.localized) }
				alert.url.localized?.takeIf { it.startsWith("http") }?.let { href ->
					val context = LocalContext.current
					// Un `TextButton` réserverait 48 dp de haut, même entouré de vide.
					Text(string(R.string.learn_more), Modifier.tappable { context.browse(href) }, scheme.primary, style = Type.labelLarge)
				}
			}
		}
	}
}

@Composable
private fun AlertImage(href: String, label: String?) {
	when (val image = rememberRemoteImage(href)) {
		is Remote.Loaded -> Image(
			image.value, label ?: string(R.string.illustration),
			// Un pixel par point au plus, comme sur le site : agrandie, une petite image serait floue.
			Modifier.widthIn(max = image.value.width.dp).fillMaxWidth().aspectRatio(image.value.width.toFloat() / image.value.height)
				.clip(RoundedCornerShape(6.dp)),
		)
		Remote.Unavailable -> Text(string(R.string.image_unavailable), color = scheme.onSurfaceVariant, style = Type.bodySmall)
		Remote.Loading -> Loading()
	}
}

private fun effect(alert: ServiceAlert): Pair<String, Tone> = when (alert.effect) {
	"NO_SERVICE" -> string(R.string.no_service) to Tone.RED
	"REDUCED_SERVICE" -> string(R.string.reduced_service) to Tone.ORANGE
	"SIGNIFICANT_DELAYS" -> string(R.string.significant_delays) to Tone.ORANGE
	"DETOUR" -> string(R.string.detour) to Tone.ORANGE
	"STOP_MOVED" -> string(R.string.stop_moved) to Tone.AMBER
	"MODIFIED_SERVICE" -> string(R.string.modified_service) to Tone.AMBER
	"ADDITIONAL_SERVICE" -> string(R.string.additional_service) to Tone.SKY
	"ACCESSIBILITY_ISSUE" -> string(R.string.accessibility) to Tone.SKY
	"NO_EFFECT" -> string(R.string.information) to Tone.NEUTRAL
	else -> string(R.string.disruption) to Tone.NEUTRAL
}

private fun label(period: ServiceAlert.Period, now: Instant): String? {
	val start = period.start?.instant
	val end = period.end?.instant
	return when {
		start != null && end != null -> string(R.string.from_date_to_date, start.day(), end.day())
		start != null -> string(if (start > now) R.string.starting_date else R.string.since_date, start.day())
		end != null -> string(R.string.until_date, end.day())
		else -> null
	}
}

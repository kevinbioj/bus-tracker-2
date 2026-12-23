package fr.kevinbioj.bustracker.views

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.Network
import fr.kevinbioj.bustracker.data.PositionKind
import fr.kevinbioj.bustracker.data.ServiceAlert
import fr.kevinbioj.bustracker.data.StopEvent
import fr.kevinbioj.bustracker.data.VehicleType
import fr.kevinbioj.bustracker.support.APIDate
import fr.kevinbioj.bustracker.support.hexColor
import fr.kevinbioj.bustracker.support.plainText
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import java.time.Instant

enum class Tone(val background: Color?) {
	NEUTRAL(null),
	GREEN(Color(0xFF15803D)),
	ORANGE(Color(0xFFC2410C)),
	RED(Color(0xFFB91C1C)),
	SKY(Color(0xFF0369A1)),
	AMBER(Color(0xFFD97706));

	val fill: Color @Composable get() = background ?: palette.softFill
	val content: Color @Composable get() = if (background == null) palette.label else Color.White
}

@Composable
fun Chip(text: String, symbol: ImageVector? = null, tone: Tone = Tone.NEUTRAL, modifier: Modifier = Modifier) {
	Row(
		modifier.height(26.dp).background(tone.fill, RoundedCornerShape(7.dp)).padding(horizontal = 8.dp),
		Arrangement.spacedBy(4.dp),
		Alignment.CenterVertically,
	) {
		if (symbol != null) Symbol(symbol, 15.dp, tone.content)
		Text(text, color = tone.content, style = Type.footnote.semibold.digits, maxLines = 1)
	}
}

@Composable
fun PlatformBadge(code: String) {
	Box(
		Modifier.defaultMinSize(18.dp, 18.dp).background(palette.label.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
			.padding(horizontal = 5.dp).semantics { contentDescription = "Quai $code" },
		Alignment.Center,
	) { Text(code, color = palette.background, style = Type.caption.copy(fontWeight = FontWeight.Bold)) }
}

/** Les ondes partent de l'heure, à droite, comme sur la version web. */
@Composable
fun RealtimeMark(tint: Color) = Symbol(Symbols.realtime, 11.dp, tint, Modifier.scale(-1f, 1f), "Temps réel")

/** Couleur d'un passage selon son sort. */
@Composable
fun StopEvent.color(isRealtime: Boolean): Color = when {
	isSkipped -> palette.cancelled
	isExtra -> palette.extraCall
	isRealtime -> palette.onTime
	else -> palette.label
}

/** Ce qu'on dit de la nature d'une position, du plus fiable au moins fiable. */
val PositionKind.label: String
	get() = when (this) {
		PositionKind.GPS -> "GPS"
		PositionKind.ESTIMATED -> "Estimée"
		PositionKind.SCHEDULED -> "Théorique"
	}
val PositionKind.title: String get() = if (this == PositionKind.GPS) "Position GPS" else "Position ${label.lowercase()}"
val PositionKind.tone: Tone
	get() = when (this) {
		PositionKind.GPS -> Tone.GREEN
		PositionKind.ESTIMATED -> Tone.ORANGE
		PositionKind.SCHEDULED -> Tone.RED
	}

val VehicleType.symbol: ImageVector
	get() = when (this) {
		VehicleType.TRAMWAY -> Symbols.tram
		VehicleType.SUBWAY -> Symbols.subway
		VehicleType.RAIL -> Symbols.train
		VehicleType.FUNICULAR, VehicleType.GONDOLA -> Symbols.cableCar
		VehicleType.FERRY -> Symbols.boat
		VehicleType.TROLLEY, VehicleType.BUS, VehicleType.COACH, VehicleType.UNKNOWN -> Symbols.bus
	}

// MARK: Images distantes

val Line.background: Color get() = hexColor(color ?: Line.DEFAULT_COLOR) ?: Color.Black
val Line.foreground: Color get() = hexColor(textColor ?: Line.DEFAULT_TEXT_COLOR) ?: Color.White

@Composable
fun rememberRemoteImage(href: String): ImageBitmap? {
	val images = LocalModel.current.images
	val image by produceState(images.cached(href), href) {
		value = images.cached(href)
		value = images.image(href)
	}
	return image
}

@Composable
fun NetworkLogo(network: Network?, modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center) {
	val isDark = isSystemInDarkTheme()
	val href = if (isDark) network?.darkModeLogoHref ?: network?.logoHref else network?.logoHref
	if (network != null && href != null) {
		// Un logo pensé pour un fond clair garde le sien.
		val needsBackdrop = isDark && network.darkModeLogoHref == null
		val image = rememberRemoteImage(href)
		Box(
			modifier.then(
				if (needsBackdrop) Modifier.background(Color.White, RoundedCornerShape(5.dp)).padding(3.dp) else Modifier,
			),
			alignment,
		) {
			if (image != null) Image(image, network.name, Modifier.matchParentSize(), alignment, ContentScale.Fit)
		}
	} else {
		val color = hexColor(network?.color) ?: palette.secondary
		Box(modifier.background(color.copy(alpha = 0.15f), RoundedCornerShape(8.dp)), Alignment.Center) {
			Symbol(Symbols.bus, 18.dp, color)
		}
	}
}

/** Pictogramme de la ligne quand le réseau en fournit un, pastille à ses couleurs sinon. */
@Composable
fun LineBadge(line: Line?, height: Dp = 28.dp, maxWidth: Dp = 88.dp) {
	val image = line?.cartridgeHref?.let { rememberRemoteImage(it) }
	if (image != null) {
		Image(
			image, line.label,
			Modifier.height(height).widthIn(max = maxWidth), Alignment.CenterStart, ContentScale.Fit,
		)
		return
	}
	Box(
		Modifier.height(height).widthIn(min = height * 1.15f, max = maxWidth)
			.background(line?.background ?: Color.Black, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp),
		Alignment.Center,
	) {
		val text = line?.shortNumber ?: "?"
		// Un nom long se tasse avant d'être coupé.
		val size = height.value * 0.57f * (6f / text.length.coerceAtLeast(6)).coerceAtLeast(0.6f)
		Text(
			text, color = line?.foreground ?: Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
			style = Type.body.copy(fontSize = size.sp, lineHeight = size.sp * 1.1f, fontWeight = FontWeight.Bold),
		)
	}
}

// MARK: Info trafic

@Composable
fun AlertsButton(title: String, alerts: List<ServiceAlert>, isCompact: Boolean = false) {
	if (alerts.isEmpty()) return
	var isPresented by remember { mutableStateOf(false) }
	val modifier = Modifier.tappable { isPresented = true }
	if (isCompact) {
		Row(
			Modifier.clip(CircleShape).then(modifier).defaultMinSize(28.dp, 28.dp).background(Tone.AMBER.fill)
				.padding(horizontal = if (alerts.size > 1) 8.dp else 0.dp)
				.semantics { contentDescription = "Info trafic (${alerts.size})" },
			Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
			Alignment.CenterVertically,
		) {
			Symbol(Symbols.warning, 16.dp, Color.White)
			if (alerts.size > 1) Text("${alerts.size}", color = Color.White, style = Type.footnote.copy(fontWeight = FontWeight.Bold))
		}
	} else {
		Chip("Info trafic (${alerts.size})", Symbols.warning, Tone.AMBER, Modifier.clip(RoundedCornerShape(7.dp)).then(modifier))
	}
	if (isPresented) ModalSheet({ isPresented = false }) { AlertsScreen(title, alerts) }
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
	Column(Modifier.fillMaxWidth().tappable(onClick = toggle).padding(horizontal = 20.dp, vertical = 12.dp)) {
		Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
			Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
					Chip(label, tone = tone)
					period(alert)?.let { Text(it, color = palette.secondary, style = Type.caption) }
				}
				Text(alert.header.localized ?: label, style = Type.subheadline.semibold)
			}
			Symbol(if (isExpanded) Symbols.expand else Symbols.next, 22.dp, palette.accent)
		}
		AnimatedVisibility(isExpanded) {
			Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
				val description = alert.description?.localized
				if (description != null && description != alert.header.localized) Text(description.plainText(), style = Type.callout)
				alert.url?.localized?.takeIf { it.startsWith("http") }?.let { href ->
					val context = LocalContext.current
					Text(
						"En savoir plus",
						Modifier.tappable { context.browse(href) },
						palette.accent, style = Type.body,
					)
				}
			}
		}
	}
}

private fun effect(alert: ServiceAlert): Pair<String, Tone> = when (alert.effect) {
	"NO_SERVICE" -> "Service interrompu" to Tone.RED
	"REDUCED_SERVICE" -> "Service réduit" to Tone.ORANGE
	"SIGNIFICANT_DELAYS" -> "Retards importants" to Tone.ORANGE
	"DETOUR" -> "Déviation" to Tone.ORANGE
	"STOP_MOVED" -> "Arrêt déplacé" to Tone.AMBER
	"MODIFIED_SERVICE" -> "Service modifié" to Tone.AMBER
	"ADDITIONAL_SERVICE" -> "Service renforcé" to Tone.SKY
	"ACCESSIBILITY_ISSUE" -> "Accessibilité" to Tone.SKY
	"NO_EFFECT" -> "Information" to Tone.NEUTRAL
	else -> "Perturbation" to Tone.NEUTRAL
}

private fun period(alert: ServiceAlert): String? {
	val periods = listOf(alert.impactPeriods, alert.communicationPeriods, alert.activePeriods).firstOrNull { !it.isNullOrEmpty() }
	val ranges = periods.orEmpty().map { it.start?.let(APIDate::parse) to it.end?.let(APIDate::parse) }
	val now = Instant.now()
	val (start, end) = ranges.firstOrNull { (start, end) -> (start == null || start <= now) && (end == null || end > now) }
		?: ranges.firstOrNull() ?: return null
	fun day(date: Instant) = APIDate.format(date, "dd/MM/yyyy")
	return when {
		start != null && end != null -> "Du ${day(start)} au ${day(end)}"
		start != null -> "${if (start > now) "À partir du" else "Depuis le"} ${day(start)}"
		end != null -> "Jusqu'au ${day(end)}"
		else -> null
	}
}

/** Le français, à défaut la traduction sans langue, à défaut la première venue. */
private val List<ServiceAlert.Translation>.localized: String?
	get() = (firstOrNull { it.language?.lowercase()?.startsWith("fr") == true } ?: firstOrNull { it.language == null } ?: firstOrNull())?.text

package fr.kevinbioj.bustracker.journeys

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.minutesBetween
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.semibold
import java.time.Instant

@Composable
fun CallRow(
	call: Call,
	status: CallStatus,
	isFirst: Boolean,
	/** Un arrêt précède celui-ci, affiché ou déjà desservi. */
	hasPrevious: Boolean,
	isLast: Boolean,
	isAdded: Boolean,
	color: Color,
	format: TimeFormat,
	showsCode: Boolean,
	now: Instant,
	/** Arrêt où l'on monte : seule l'heure de départ y compte. */
	isBoarding: Boolean = false,
) {
	val isSkipped = status == CallStatus.SKIPPED
	val isDwelling = isFirst && !isSkipped && isDwelling(call, now)
	// À quai, c'est le départ qui compte : être arrivé avant son heure de départ n'est pas une avance.
	val time = call.arrival.takeUnless { isDwelling || isBoarding } ?: call.departure
	val isAbsolute = format.isAbsolute(time.best.instant, now)
	val label = if (isSkipped && !isAbsolute) "Supprimé" else time.best.label(format, now, imminent = "Imminent")
	val note = when {
		isDwelling -> "À quai"
		isSkipped -> "Arrêt non desservi"
		status == CallStatus.UNSCHEDULED -> "Desserte supplémentaire"
		else -> null
	}
	val details = listOfNotNull(call.stopCode.takeIf { showsCode }, note).joinToString(" • ")
	val accent = status.color(isRealtime = isAdded || time.expected != null)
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
			if (isSkipped) {
				Box(Modifier.size(14.dp).background(palette.cancelled, CircleShape), Alignment.Center) {
					Symbol(Symbols.close, 11.dp, Color.White)
				}
			} else {
				Box(
					Modifier.size(if (isLast || isBoarding) 17.dp else 14.dp)
						.background(if (status == CallStatus.UNSCHEDULED) palette.extraCall else palette.background, CircleShape)
						.border(3.dp, color, CircleShape),
				)
			}
		}
		Column(Modifier.weight(1f).padding(vertical = 7.dp), Arrangement.spacedBy(1.dp)) {
			Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(
					call.stopName, Modifier.weight(1f, fill = false), if (isSkipped) palette.secondary else palette.label,
					style = if (isLast || isBoarding) Type.callout.bold else Type.callout, maxLines = 2, overflow = TextOverflow.Ellipsis,
					textDecoration = TextDecoration.LineThrough.takeIf { isSkipped },
				)
				call.platformName?.let { PlatformBadge(it) }
				flag(call, isLast)?.let { (symbol, description) -> Symbol(symbol, 15.dp, palette.secondary, description = description) }
			}
			if (details.isNotEmpty()) Text(details, color = palette.secondary, style = Type.caption)
		}
		Column(horizontalAlignment = Alignment.End) {
			Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
				if (call.departure.expected != null) RealtimeMark(accent)
				Text(
					label, color = accent, style = Type.callout.bold.digits,
					textDecoration = TextDecoration.LineThrough.takeIf { isSkipped && isAbsolute },
				)
			}
			delay(time).takeIf { status == CallStatus.SCHEDULED && !isAdded }?.let { delay ->
				Text(
					if (delay > 0) "+$delay'" else "$delay'",
					color = if (delay > 0) palette.doubtful else palette.cancelled, style = Type.caption.semibold.digits,
				)
			}
		}
		Symbol(Symbols.next, 14.dp, palette.tertiary)
	}
}

private fun isDwelling(call: Call, now: Instant): Boolean {
	val arrival = call.arrival?.best?.instant ?: return false
	val departure = call.departure.best.instant
	return arrival < departure && now in arrival..departure
}

private fun delay(time: Call.Time): Long? =
	time.expected?.let { minutesBetween(time.aimed.instant, it.instant) }?.takeIf { it != 0L }

private fun flag(call: Call, isLast: Boolean): Pair<ImageVector, String>? {
	val flags = call.flags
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

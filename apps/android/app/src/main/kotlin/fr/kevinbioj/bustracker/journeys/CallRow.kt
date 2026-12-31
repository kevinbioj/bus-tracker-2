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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.SheetRoute
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.stops.PlatformBadge
import fr.kevinbioj.bustracker.ui.LocalSheet
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable

private const val PAST = 0.5f

/**
 * Estompe des arrêts déjà passés : la rangée [index] d'une liste où la rangée [next] est la première à ne pas l'être. Le
 * tracé reprend sa force d'un arrêt à l'autre, sans coupure entre leurs deux rangées.
 */
class CallFade(index: Int, next: Int) {
	val row = if (index < next) PAST else 1f
	val above = if (index == next && index > 0) (PAST + 1) / 2 else row
	val below = if (index == next - 1) (PAST + 1) / 2 else row

	companion object {
		val NONE = CallFade(index = 0, next = 0)
	}
}

@Composable
fun CallRow(state: CallState, line: Line?, isFirst: Boolean, hasPrevious: Boolean, fade: CallFade, modifier: Modifier = Modifier) {
	val model = LocalModel.current
	CallLayout(
		state, line, isFirst, hasPrevious, if (state.isEmphasized) Type.bodyLarge.bold else Type.bodyLarge,
		modifier.tappable { model.push(SheetRoute.Stop(state.call.stopRef)) }, fade,
	) {
		TimeMark(
			state.label(model.settings.timeFormat), state.accent, Type.bodyLarge,
			isRealtime = state.isRealtime, isStruck = state.isSkipped,
		)
		state.delay?.let { delay ->
			Text(
				if (delay > 0) "+$delay'" else "$delay'",
				color = if (delay > 0) palette.doubtful else palette.cancelled, style = Type.bodySmall.semibold.digits,
			)
		}
	}
}

@Composable
fun CallLayout(
	state: CallState,
	line: Line?,
	isFirst: Boolean,
	hasPrevious: Boolean,
	nameStyle: TextStyle,
	modifier: Modifier = Modifier,
	fade: CallFade = CallFade.NONE,
	trailing: (@Composable () -> Unit)? = null,
) {
	val settings = LocalModel.current.settings
	val call = state.call
	val backdrop = LocalSheet.current?.color ?: scheme.surface
	val color = line?.let { Color(it.colors.background) } ?: scheme.onSurfaceVariant
	val details = listOfNotNull(call.stopCode.takeIf { settings.showStopCode }, state.note).joinToString(" • ")
	val travelled by animateFloatAsState(if (hasPrevious) 1f else 0f, tween(800), label = "travelled")
	val above by animateFloatAsState(fade.above, tween(600), label = "above")
	val alpha by animateFloatAsState(fade.row, tween(600), label = "row")
	val below by animateFloatAsState(fade.below, tween(600), label = "below")

	Row(
		modifier.padding(horizontal = 16.dp).fillMaxWidth().defaultMinSize(minHeight = 48.dp).drawBehind {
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
				drawRect(
					Brush.verticalGradient(listOf(color.copy(alpha = above), color.copy(alpha = alpha)), startY = 0f, endY = middle),
					Offset(left, 0f), Size(width, middle),
				)
			}
			if (!state.isLast) {
				// Les tronçons se chevauchent d'un pixel, sauf estompés : c'est alors le chevauchement qui se verrait.
				val overlap = if (below == 1f) 1 else 0
				drawRect(
					Brush.verticalGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = below)), startY = middle, endY = size.height),
					Offset(left, middle), Size(width, size.height - middle + overlap),
				)
			}
		},
		Arrangement.spacedBy(12.dp),
		Alignment.CenterVertically,
	) {
		Box(Modifier.width(16.dp), Alignment.Center) {
			if (state.isSkipped) {
				Box(Modifier.size(14.dp).background(backdrop, CircleShape).alpha(alpha).background(palette.cancelled, CircleShape), Alignment.Center) {
					Symbol(Symbols.close, 11.dp, Color.White)
				}
			} else {
				Box(
					Modifier.size(if (state.isEmphasized) 17.dp else 14.dp)
						.background(backdrop, CircleShape)
						.alpha(alpha)
						.background(if (state.status == CallStatus.UNSCHEDULED) palette.extraCall else scheme.surface, CircleShape)
						.border(3.dp, color, CircleShape),
				)
			}
		}
		Column(Modifier.weight(1f).alpha(alpha).padding(vertical = 7.dp), Arrangement.spacedBy(1.dp)) {
			Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(
					call.stopName, Modifier.weight(1f, fill = false), if (state.isSkipped) scheme.onSurfaceVariant else scheme.onSurface,
					style = nameStyle, maxLines = 2, overflow = TextOverflow.Ellipsis,
					textDecoration = TextDecoration.LineThrough.takeIf { state.isSkipped },
				)
				call.platformName?.let { PlatformBadge(it) }
				state.flag?.let { (symbol, description) -> Symbol(symbol, 15.dp, scheme.onSurfaceVariant, description = description) }
			}
			if (details.isNotEmpty()) Text(details, color = scheme.onSurfaceVariant, style = Type.bodySmall)
		}
		if (trailing != null) Column(Modifier.alpha(alpha), horizontalAlignment = Alignment.End) { trailing() }
	}
}

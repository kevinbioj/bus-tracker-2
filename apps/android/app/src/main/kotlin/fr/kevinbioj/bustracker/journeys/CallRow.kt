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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable

@Composable
fun CallRow(
	state: CallState,
	line: Line?,
	/** Un arrêt précède celui-ci, affiché ou déjà desservi. */
	hasPrevious: Boolean,
	format: TimeFormat,
	modifier: Modifier = Modifier,
) {
	val navigate = LocalNavigate.current
	val showsCode = LocalModel.current.settings.showStopCode
	val call = state.call
	val color = line?.let { Color(it.colors.background) } ?: scheme.onSurfaceVariant
	val details = listOfNotNull(call.stopCode.takeIf { showsCode }, state.note).joinToString(" • ")
	// Le chemin déjà fait sort du fondu et s'étire jusqu'au prochain arrêt.
	val travelled by animateFloatAsState(if (hasPrevious) 1f else 0f, tween(800), label = "travelled")

	Row(
		modifier.tappable { navigate(Route.Stop(call.stopRef)) }.padding(horizontal = 16.dp).fillMaxWidth().defaultMinSize(minHeight = 48.dp).drawBehind {
			val width = 4.dp.toPx()
			val left = 8.dp.toPx() - width / 2
			val middle = size.height / 2
			if (state.isCurrent) {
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
			if (!state.isLast) drawRect(color, Offset(left, middle), Size(width, size.height - middle + 1))
		},
		Arrangement.spacedBy(12.dp),
		Alignment.CenterVertically,
	) {
		Box(Modifier.width(16.dp), Alignment.Center) {
			if (state.isSkipped) {
				Box(Modifier.size(14.dp).background(palette.cancelled, CircleShape), Alignment.Center) {
					Symbol(Symbols.close, 11.dp, Color.White)
				}
			} else {
				Box(
					Modifier.size(if (state.isEmphasized) 17.dp else 14.dp)
						.background(if (state.status == CallStatus.UNSCHEDULED) palette.extraCall else scheme.surface, CircleShape)
						.border(3.dp, color, CircleShape),
				)
			}
		}
		Column(Modifier.weight(1f).padding(vertical = 7.dp), Arrangement.spacedBy(1.dp)) {
			Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(
					call.stopName, Modifier.weight(1f, fill = false), if (state.isSkipped) scheme.onSurfaceVariant else scheme.onSurface,
					style = if (state.isEmphasized) Type.bodyLarge.bold else Type.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
					textDecoration = TextDecoration.LineThrough.takeIf { state.isSkipped },
				)
				call.platformName?.let { PlatformBadge(it) }
				state.flag?.let { (symbol, description) -> Symbol(symbol, 15.dp, scheme.onSurfaceVariant, description = description) }
			}
			if (details.isNotEmpty()) Text(details, color = scheme.onSurfaceVariant, style = Type.bodySmall)
		}
		Column(horizontalAlignment = Alignment.End) {
			TimeMark(
				state.label(format), state.accent, Type.bodyLarge,
				isRealtime = call.departure.expected != null, isStruck = state.isSkipped && state.isAbsolute(format),
			)
			state.delay?.let { delay ->
				Text(
					if (delay > 0) "+$delay'" else "$delay'",
					color = if (delay > 0) palette.doubtful else palette.cancelled, style = Type.bodySmall.semibold.digits,
				)
			}
		}
	}
}

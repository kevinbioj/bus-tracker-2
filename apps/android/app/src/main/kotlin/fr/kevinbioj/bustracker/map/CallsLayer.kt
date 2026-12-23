package fr.kevinbioj.bustracker.map

import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.support.Coordinate
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconOffset

/** Arrêts de la course sélectionnée. */
internal class CallsLayer(private val content: MapContent, private val canvas: MapCanvas) {
	private companion object {
		const val SOURCE = "bt-calls"
		const val LABELS_MIN_ZOOM = 11f
	}

	private data class Displayed(val coordinate: Coordinate, val order: Int, val dot: CallImage, val name: TagImage)

	val dots = icons("$SOURCE-icons", SOURCE, "icon")
	val names = labels("$SOURCE-labels", SOURCE, iconAnchor(Property.ICON_ANCHOR_TOP_LEFT), iconOffset(arrayOf(10f, -8f)))
		.apply { minZoom = LABELS_MIN_ZOOM }

	init {
		canvas.addSource(SOURCE)
	}

	suspend fun run() {
		snapshotFlow(::displayed).collect { calls ->
			canvas.show(
				SOURCE,
				calls.map { call ->
					point(call.coordinate) {
						set("icon", call.dot)
						set("label", call.name)
						set("order", call.order)
					}
				},
			)
		}
	}

	private fun displayed(): List<Displayed> {
		val (journey, _, colors, showsCalls) = content.journey ?: return emptyList()
		if (!showsCalls) return emptyList()
		return journey.calls.orEmpty().mapNotNull { call ->
			Displayed(
				coordinate = call.coordinate ?: return@mapNotNull null,
				order = call.stopOrder,
				dot = CallImage(colors, call.isSkipped, isExtra = call.isExtra && !journey.isAdded),
				name = TagImage(call.stopName, colors.fill, colors.stroke, alpha = if (call.isSkipped) 0.4f else 0.8f),
			)
		}
	}
}

/** Supprimé, un arrêt devient une croix ; ajouté, il passe au jaune. */
private data class CallImage(private val colors: LineColors, private val isSkipped: Boolean, private val isExtra: Boolean) : MarkerImage() {
	override val width = 14f
	override val height = 14f

	override fun draw(canvas: Canvas) {
		if (isSkipped) {
			for (paint in listOf(stroke(Color.WHITE, 4.5f), stroke(0xFFEF4444.toInt(), 2.25f))) {
				canvas.drawLine(3.5f, 3.5f, 10.5f, 10.5f, paint)
				canvas.drawLine(10.5f, 3.5f, 3.5f, 10.5f, paint)
			}
			return
		}
		canvas.drawCircle(7f, 7f, 5.5f, fill(if (isExtra) Color.WHITE else hex(colors.fill, Color.BLACK)))
		canvas.drawCircle(7f, 7f, 4f, fill(if (isExtra) 0xFFCA8A04.toInt() else hex(colors.stroke, Color.WHITE)))
	}
}

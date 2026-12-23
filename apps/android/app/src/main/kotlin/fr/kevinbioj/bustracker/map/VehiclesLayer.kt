package fr.kevinbioj.bustracker.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.data.VehicleMarker
import fr.kevinbioj.bustracker.support.Coordinate
import kotlin.math.hypot
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.maplibre.android.style.expressions.Expression.all
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.linear
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.switchCase
import org.maplibre.android.style.expressions.Expression.toColor
import org.maplibre.android.style.expressions.Expression.zoom
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconOpacity
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.symbolSortKey
import org.maplibre.android.style.layers.SymbolLayer

/** Au-delà de [ENTER_DOTS] véhicules, de simples points ; en deçà de [LEAVE_DOTS], des marqueurs complets et animés. */
internal class VehiclesLayer(private val content: MapContent, private val canvas: MapCanvas, private val camera: MapCamera) {
	private companion object {
		const val MARKERS = "bt-vehicles"
		const val DOTS = "bt-dots"
		const val ENTER_DOTS = 500
		const val LEAVE_DOTS = 350
		const val LABELS_MIN_ZOOM = 13f
		const val MOVE_DURATION = 1000L
		const val FRAME = 66L
		const val DOTS_PERIOD = 4000L

		/** Un bond plus long, en dp, n'est pas un déplacement : le véhicule y apparaît directement. */
		const val LONGEST_MOVE = 200
	}

	private data class Input(val markers: Map<String, VehicleMarker>, val selectedId: String?, val showsNumbers: Boolean)

	private class Displayed(var marker: VehicleMarker) {
		private var from = marker.coordinate
		private var to = from
		private var startedAt = 0L

		fun isMoving(now: Long) = from != to && now - startedAt < MOVE_DURATION

		fun position(now: Long): Coordinate {
			val ratio = ((now - startedAt).toDouble() / MOVE_DURATION).coerceIn(0.0, 1.0)
			if (ratio >= 1) return to
			return Coordinate(
				from.latitude + (to.latitude - from.latitude) * ratio,
				from.longitude + (to.longitude - from.longitude) * ratio,
			)
		}

		fun update(marker: VehicleMarker, now: Long, limit: Double) {
			val (current, target) = position(now) to marker.coordinate
			val (a, b) = current.world to target.world
			this.marker = marker
			from = if (hypot(b.x - a.x, b.y - a.y) > limit) target else current
			to = target
			startedAt = now
		}
	}

	private class DrawnDots(val ids: Set<String>, val at: Long)

	private val displayed = HashMap<String, Displayed>()
	private var drawnDots: DrawnDots? = null

	val dots: CircleLayer
	val halos = icons("$MARKERS-halos", MARKERS, "halo", symbolSortKey(get("stack")))
	val arrows = icons(
		"$MARKERS-arrows", MARKERS, "arrow", symbolSortKey(get("stack")),
		iconRotate(get("bearing")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
		iconOpacity(
			interpolate(linear(), zoom(), stop(10, switchCase(get("selected"), literal(1f), literal(0f))), stop(12, literal(1f))),
		),
	)
	val markers = icons("$MARKERS-dots", MARKERS, "dot", symbolSortKey(get("stack")))
	val names = below("$MARKERS-labels").withFilter(all(has("label"), eq(get("selected"), false)))
	val selectedName = below("$MARKERS-selected-label").withFilter(all(has("label"), eq(get("selected"), true)))

	private fun below(id: String): SymbolLayer =
		labels(id, MARKERS, iconAnchor(Property.ICON_ANCHOR_TOP), iconOffset(arrayOf(0f, 12f)))

	init {
		fun radius(share: Float) = interpolate(linear(), zoom(), stop(7.5, 3.5f * share), stop(11.5, 7.5f * share))
		dots = CircleLayer("$DOTS-circles", DOTS).withProperties(
			circleColor(toColor(get("fill"))), circleStrokeColor(toColor(get("stroke"))), circleRadius(radius(0.7f)), circleStrokeWidth(radius(0.3f)),
		)
		canvas.addSource(MARKERS)
		canvas.addSource(DOTS)
	}

	suspend fun run() = coroutineScope {
		launch {
			snapshotFlow { content.isLineFiltered }.collect { names.minZoom = if (it) 0f else LABELS_MIN_ZOOM }
		}
		snapshotFlow { Input(content.vehicles, content.selectedVehicleId, content.showsVehicleNumbers) }.collectLatest { input ->
			val usesDots = input.markers.size > if (drawnDots != null) LEAVE_DOTS else ENTER_DOTS
			coroutineScope {
				launch { drawDots(if (usesDots) input.markers else emptyMap()) }
				animate(input, if (usesDots) input.markers.filterKeys { it == input.selectedId } else input.markers)
			}
		}
	}

	private suspend fun animate(input: Input, markers: Map<String, VehicleMarker>) {
		val now = System.currentTimeMillis()
		displayed.keys.retainAll(markers.keys)
		for ((id, marker) in markers) {
			val known = displayed.getOrPut(id) { Displayed(marker) }
			if (known.marker != marker) known.update(marker, now, LONGEST_MOVE / camera.worldSize)
		}
		do {
			// Un déplacement reste sous le dp d'une étape à l'autre : inutile de suivre l'affichage.
			canvas.show(MARKERS, displayed.values.map { feature(it, input) })
			delay(FRAME)
		} while (displayed.values.any { it.isMoving(System.currentTimeMillis() - FRAME) })
	}

	private fun feature(vehicle: Displayed, input: Input): MapCanvas.FeatureBuilder {
		val marker = vehicle.marker
		val isSelected = marker.id == input.selectedId
		val text = listOfNotNull(marker.lineNumber, marker.vehicleNumber?.takeIf { input.showsNumbers }?.let { "n°$it" }).joinToString(" | ")
		val priority = (hash(marker.id) % 200u).toInt()
		return point(vehicle.position(System.currentTimeMillis())) {
			set("selected", isSelected)
			set("stack", if (isSelected) Int.MAX_VALUE else priority)
			set("order", -priority)
			set("dot", DotImage(marker.fillColor, marker.color))
			marker.position.bearing?.let {
				set("bearing", it)
				set("arrow", ArrowImage(marker.fillColor, marker.color))
			}
			if (isSelected) set("halo", HaloImage(marker.fillColor))
			if (text.isNotEmpty()) set("label", TagImage(text, marker.fillColor, marker.color))
		}
	}

	/** Redessiner des milliers de points coûte cher et, à cette échelle, un déplacement d'une seconde ne se voit pas. */
	private suspend fun drawDots(markers: Map<String, VehicleMarker>) {
		val drawn = drawnDots
		if (markers.isEmpty()) {
			if (drawn != null) canvas.show(DOTS, emptyList())
			drawnDots = null
			return
		}
		// Des véhicules qui entrent dans l'emprise quand la carte bouge, eux, n'attendent pas.
		if (drawn != null && markers.keys.count { it !in drawn.ids } <= 50) delay(drawn.at + DOTS_PERIOD - System.currentTimeMillis())
		drawnDots = DrawnDots(markers.keys, System.currentTimeMillis())
		canvas.show(
			DOTS,
			markers.values.map { marker ->
				point(marker.coordinate) {
					set("fill", css(marker.fillColor, "#000000"))
					set("stroke", css(marker.color, "#FFFFFF"))
				}
			},
		)
	}
}

/** Propre à la course, mais stable d'une mise à jour à l'autre. */
private fun hash(id: String): UInt =
	id.encodeToByteArray().fold(2_166_136_261u) { hash, byte -> (hash xor byte.toUByte().toUInt()) * 16_777_619u }

/** Un léger décalage garde distincts deux véhicules calculés au même point. */
internal val VehicleMarker.coordinate: Coordinate
	get() {
		val coordinate = Coordinate(position.latitude, position.longitude)
		if (position.type != "COMPUTED") return coordinate
		val hash = hash(id)
		fun meters(bits: UInt) = (bits.toDouble() / 65_535 * 2 - 1) * 2.5
		return coordinate.offset(north = meters(hash and 0xFFFFu), east = meters(hash shr 16))
	}

private data class DotImage(private val fill: String?, private val stroke: String?) : MarkerImage() {
	override val width = 24f
	override val height = 24f

	override fun draw(canvas: Canvas) {
		canvas.drawCircle(12f, 12f, 8.75f, fill(hex(stroke, Color.WHITE)).apply { setShadowLayer(1.5f, 0f, 0.5f, shadowColor) })
		canvas.drawCircle(12f, 12f, 6.25f, fill(hex(fill, Color.BLACK)))
	}
}

/** Pointe tournée vers le nord, à faire pivoter autour du centre de l'image. */
private data class ArrowImage(private val fill: String?, private val stroke: String?) : MarkerImage() {
	override val width = 44f
	override val height = 44f

	override fun draw(canvas: Canvas) {
		val path = Path().apply {
			moveTo(22f, 4f)
			lineTo(29.5f, 18f)
			lineTo(14.5f, 18f)
			close()
		}
		canvas.drawPath(path, stroke(hex(stroke, Color.WHITE), 3f))
		canvas.drawPath(path, fill(hex(fill, Color.BLACK)))
	}
}

private data class HaloImage(private val fill: String?) : MarkerImage() {
	override val width = 64f
	override val height = 64f

	override fun draw(canvas: Canvas) {
		val color = hex(fill, Color.BLACK)
		canvas.drawCircle(32f, 32f, 31f, fill(translucent(color, 0.22f)))
		canvas.drawCircle(32f, 32f, 30.5f, stroke(translucent(color, 0.6f), 1.5f))
	}
}

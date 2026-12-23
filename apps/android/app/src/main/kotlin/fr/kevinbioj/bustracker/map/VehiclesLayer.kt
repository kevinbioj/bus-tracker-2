package fr.kevinbioj.bustracker.map

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeOpacity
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

		/** Quand un véhicule est sélectionné, les autres s'estompent pour le laisser ressortir. */
		const val DIMMED_OPACITY = 0.45f
	}

	private data class Input(
		val markers: Map<String, VehicleMarker>, val request: Int, val selectedId: String?, val showsNumbers: Boolean,
	) {
		val dimsOthers = selectedId in markers
	}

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

	private class DrawnDots(val request: Int, val at: Long)

	private val displayed = HashMap<String, Displayed>()
	private var drawnDots: DrawnDots? = null

	val dots: CircleLayer
	val glows = icons("$MARKERS-glows", MARKERS, "glow", symbolSortKey(get("stack")))
	val arrows = icons(
		"$MARKERS-arrows", MARKERS, "arrow", symbolSortKey(get("stack")),
		iconRotate(get("bearing")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
		iconOpacity(
			interpolate(linear(), zoom(), stop(10, switchCase(get("selected"), literal(1f), literal(0f))), stop(12, get("opacity"))),
		),
	)
	val markers = icons("$MARKERS-dots", MARKERS, "dot", symbolSortKey(get("stack")), iconOpacity(get("opacity")))
	val names = below("$MARKERS-labels", 12f).withFilter(all(has("label"), eq(get("selected"), false)))
	val selectedName = below("$MARKERS-selected-label", 14f).withFilter(all(has("label"), eq(get("selected"), true)))

	private fun below(id: String, distance: Float): SymbolLayer =
		labels(id, MARKERS, iconAnchor(Property.ICON_ANCHOR_TOP), iconOffset(arrayOf(0f, distance)), iconOpacity(get("opacity")))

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
		snapshotFlow {
			Input(content.vehicles, content.vehiclesRequest, content.selectedVehicleId, content.showsVehicleNumbers)
		}.collectLatest { input ->
			val usesDots = input.markers.size > if (drawnDots != null) LEAVE_DOTS else ENTER_DOTS
			coroutineScope {
				val opacity = if (input.dimsOthers) DIMMED_OPACITY else 1f
				dots.setProperties(circleOpacity(opacity), circleStrokeOpacity(opacity))
				launch { drawDots(if (usesDots) input.markers else emptyMap(), input.request) }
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
			set("opacity", if (input.dimsOthers && !isSelected) DIMMED_OPACITY else 1f)
			set("stack", if (isSelected) Int.MAX_VALUE else priority)
			set("order", -priority)
			set("dot", DotImage(marker.fillColor, marker.color, isSelected))
			marker.position.bearing?.let {
				set("bearing", it)
				set("arrow", ArrowImage(marker.fillColor, marker.color, isSelected))
			}
			if (isSelected) set("glow", GlowImage(marker.fillColor))
			if (text.isNotEmpty()) set("label", TagImage(text, marker.fillColor, marker.color))
		}
	}

	/** Redessiner des milliers de points coûte cher et, à cette échelle, un déplacement d'une seconde ne se voit pas. */
	private suspend fun drawDots(markers: Map<String, VehicleMarker>, request: Int) {
		val drawn = drawnDots
		if (markers.isEmpty()) {
			if (drawn != null) canvas.show(DOTS, emptyList())
			drawnDots = null
			return
		}
		// Les véhicules de la nouvelle emprise, ou du nouveau filtre, eux, n'attendent pas.
		if (drawn != null && drawn.request == request) delay(drawn.at + DOTS_PERIOD - System.currentTimeMillis())
		drawnDots = DrawnDots(request, System.currentTimeMillis())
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

/** Un véhicule sélectionné est plus gros, avec autour de lui la place de luire. */
private abstract class VehicleImage(private val size: Float, private val isSelected: Boolean) : MarkerImage() {
	private companion object {
		const val SELECTED_SCALE = 1.3f
		const val GLOW_RADIUS = 12f
		const val MARGIN = 2 * GLOW_RADIUS
	}

	final override val width get() = if (isSelected) size * SELECTED_SCALE + 2 * MARGIN else size
	final override val height get() = width

	final override fun draw(canvas: Canvas) {
		if (isSelected) {
			canvas.translate(MARGIN, MARGIN)
			canvas.scale(SELECTED_SCALE, SELECTED_SCALE)
		}
		drawVehicle(canvas)
	}

	abstract fun drawVehicle(canvas: Canvas)

	/** Une seule ombre serait trop pâle pour se voir sur la carte. */
	protected fun glow(paint: Paint, silhouette: (Paint) -> Unit) {
		paint.setShadowLayer(GLOW_RADIUS / SELECTED_SCALE, 0f, 0f, paint.color)
		repeat(2) { silhouette(paint) }
	}
}

private data class DotImage(private val fill: String?, private val stroke: String?, private val isSelected: Boolean) :
	VehicleImage(24f, isSelected) {
	override fun drawVehicle(canvas: Canvas) {
		canvas.drawCircle(12f, 12f, 8.75f, fill(hex(stroke, Color.WHITE)).apply { setShadowLayer(1.5f, 0f, 0.5f, shadowColor) })
		canvas.drawCircle(12f, 12f, 6.25f, fill(hex(fill, Color.BLACK)))
	}
}

/** Lueur du véhicule sélectionné, de la couleur de sa ligne. */
private data class GlowImage(private val fill: String?) : VehicleImage(24f, isSelected = true) {
	override fun drawVehicle(canvas: Canvas) = glow(fill(hex(fill, Color.BLACK))) { canvas.drawCircle(12f, 12f, 8.75f, it) }
}

/**
 * Pointe tournée vers le nord, à faire pivoter autour du centre de l'image. Sa base, contour compris, tient dans le
 * disque du véhicule : ses coins n'en dépassent pas.
 */
private data class ArrowImage(private val fill: String?, private val stroke: String?, private val isSelected: Boolean) :
	VehicleImage(44f, isSelected) {
	override fun drawVehicle(canvas: Canvas) {
		val path = Path().apply {
			moveTo(22f, 4.5f)
			lineTo(28.5f, 19.5f)
			lineTo(15.5f, 19.5f)
			close()
		}
		if (isSelected) glow(stroke(hex(fill, Color.BLACK), 3f)) { canvas.drawPath(path, it) }
		canvas.drawPath(path, stroke(hex(stroke, Color.WHITE), 3f))
		canvas.drawPath(path, fill(hex(fill, Color.BLACK)))
		// Estompé, le disque laisserait voir la base de la pointe.
		canvas.drawCircle(22f, 22f, 8.25f, Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.CLEAR })
	}
}

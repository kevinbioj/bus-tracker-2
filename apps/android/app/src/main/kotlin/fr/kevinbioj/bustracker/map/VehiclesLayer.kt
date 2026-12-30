package fr.kevinbioj.bustracker.map

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.journeys.JourneyPath
import fr.kevinbioj.bustracker.journeys.PathGlide
import fr.kevinbioj.bustracker.journeys.VehicleMarker
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.LineColors
import fr.kevinbioj.bustracker.support.string
import kotlin.math.IEEErem
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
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

		/** Une course affichée garde plus longtemps son tracé par-dessus les autres véhicules. */
		const val ENTER_DOTS_AROUND_JOURNEY = 180
		const val LEAVE_DOTS_AROUND_JOURNEY = 120
		const val LABELS_MIN_ZOOM = 13f
		const val MOVE_DURATION = 1000L
		const val GLIDE_DURATION = 1500L
		const val FRAME = 66L

		/** La carte peut avancer avec le véhicule : à moins, elle saccaderait. */
		const val GLIDE_FRAME = 16L
		const val DOTS_PERIOD = 4000L
		const val DOTS_HANDOVER = 400L

		/** Un bond plus long, en dp, n'est pas un déplacement : le véhicule y apparaît directement. */
		const val LONGEST_MOVE = 200

		const val DIMMED_OPACITY = 0.45f
	}

	private data class Input(
		val markers: Map<String, VehicleMarker>, val request: Int, val selectedId: String?, val path: JourneyPath?, val showsNumbers: Boolean,
	) {
		val dimsOthers = selectedId in markers
	}

	private class Displayed(var marker: VehicleMarker) {
		private var from = marker.coordinate
		private var to = from
		private var startedAt = 0L
		private var glide: PathGlide? = null
		private var fromBearing: Double? = null
		private val duration get() = if (glide != null) GLIDE_DURATION else MOVE_DURATION

		fun isMoving(now: Long) = from != to && now - startedAt < duration

		fun isGliding(now: Long) = glide != null && isMoving(now)

		fun progress(now: Long): Double? = if (isGliding(now)) glide?.progress(glideShare(now)) else null

		private fun ratio(now: Long) = ((now - startedAt).toDouble() / duration).coerceIn(0.0, 1.0)

		/** Adoucie au départ et à l'arrivée. */
		private fun glideShare(now: Long) = ratio(now).let { it * it * (3 - 2 * it) }

		/** Pendant un glissement, le cap passe de l'ancien au nouveau par le plus court. */
		fun bearing(now: Long): Double? {
			val target = marker.bearing ?: return null
			val from = fromBearing?.takeIf { isGliding(now) } ?: return target
			return from + (target - from).IEEErem(360.0) * glideShare(now)
		}

		fun position(now: Long): Coordinate {
			val ratio = ratio(now)
			if (ratio >= 1) return to
			glide?.let { return it.coordinate(glideShare(now)) }
			return Coordinate(
				from.latitude + (to.latitude - from.latitude) * ratio,
				from.longitude + (to.longitude - from.longitude) * ratio,
			)
		}

		fun update(marker: VehicleMarker, now: Long, limit: Double, path: JourneyPath?) {
			val (current, target) = position(now) to marker.coordinate
			// Autre chose que la position a changé : le déplacement en cours se poursuit.
			if (target == to && isMoving(now)) {
				this.marker = marker
				return
			}
			fromBearing = bearing(now)
			this.marker = marker
			glide = path?.let { PathGlide.along(it, current, target) }
			from = if (glide == null && current.world.distanceTo(target.world) > limit) target else current
			to = target
			startedAt = now
		}
	}

	private class DrawnDots(val request: Int, val at: Long)

	private val displayed = HashMap<String, Displayed>()
	private var drawnDots: DrawnDots? = null
	private var dotsShownAt: Long? = null

	/** Vrai quand les véhicules, trop nombreux, ne sont plus que des points. */
	var showsDots by mutableStateOf(false)
		private set

	/** Part du tracé que le véhicule sélectionné a parcourue, tant qu'il glisse vers sa nouvelle position. */
	var glidingProgress by mutableStateOf<Double?>(null)
		private set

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
	val names = below("$MARKERS-labels", 12f, isSelected = false)
	val selectedName = below("$MARKERS-selected-label", 14f, isSelected = true)

	private fun below(id: String, distance: Float, isSelected: Boolean): SymbolLayer = labels(
		id, MARKERS, iconAnchor(Property.ICON_ANCHOR_TOP), iconOffset(arrayOf(0f, distance)), iconOpacity(get("opacity")),
		filter = eq(get("selected"), isSelected),
	)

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
			Input(content.vehicles, content.vehiclesRequest, content.selectedVehicleId, content.selectedPath, content.showsVehicleNumbers)
		}.collectLatest { input ->
			// Au-delà de ce zoom, les autres véhicules y perdraient leurs libellés.
			val favorsPath = input.dimsOthers && !content.isLineFiltered && (camera.viewport?.viewpoint?.zoom ?: 0.0) < LABELS_MIN_ZOOM
			val limit = when {
				drawnDots != null -> if (favorsPath) LEAVE_DOTS_AROUND_JOURNEY else LEAVE_DOTS
				else -> if (favorsPath) ENTER_DOTS_AROUND_JOURNEY else ENTER_DOTS
			}
			val usesDots = input.markers.size > limit
			showsDots = usesDots
			dotsShownAt = if (usesDots) dotsShownAt ?: System.currentTimeMillis() else null
			coroutineScope {
				val opacity = if (input.dimsOthers) DIMMED_OPACITY else 1f
				dots.setProperties(circleOpacity(opacity), circleStrokeOpacity(opacity))
				launch { drawDots(if (usesDots) input.markers else emptyMap(), input.request) }
				dotsShownAt?.let { shownAt ->
					withTimeoutOrNull(shownAt + DOTS_HANDOVER - System.currentTimeMillis()) {
						animate(input, input.markers.filterKeys { it == input.selectedId || it in displayed })
						awaitCancellation()
					}
				}
				animate(input, if (usesDots) input.markers.filterKeys { it == input.selectedId } else input.markers)
			}
		}
	}

	private suspend fun animate(input: Input, markers: Map<String, VehicleMarker>) {
		val now = System.currentTimeMillis()
		displayed.keys.retainAll(markers.keys)
		for ((id, marker) in markers) {
			val known = displayed.getOrPut(id) { Displayed(marker) }
			if (known.marker != marker) known.update(marker, now, LONGEST_MOVE / camera.worldSize, input.path.takeIf { id == input.selectedId })
		}
		do {
			// Un déplacement reste sous le dp d'une étape à l'autre : inutile de suivre l'affichage.
			val numberTemplate = if (input.showsNumbers) string(R.string.vehicle_number_short) else null
			canvas.show(MARKERS, displayed.values.map { feature(it, input, numberTemplate) })
			val isGliding = accompany(displayed[input.selectedId])
			delay(if (isGliding) GLIDE_FRAME else FRAME)
		} while (displayed.values.any { it.isMoving(System.currentTimeMillis() - FRAME) })
	}

	/** En suivi, la carte avance avec le véhicule qui glisse, et s'arrête avec lui. */
	private fun accompany(selected: Displayed?): Boolean {
		val now = System.currentTimeMillis()
		val isGliding = selected?.isGliding(now) == true
		glidingProgress = selected?.progress(now)
		if (selected != null && (isGliding || camera.isCarried)) camera.carry(selected.position(now), selected.bearing(now), isLast = !isGliding)
		return isGliding
	}

	private fun feature(vehicle: Displayed, input: Input, numberTemplate: String?): MapCanvas.FeatureBuilder {
		val marker = vehicle.marker
		val isSelected = marker.id == input.selectedId
		val text = listOfNotNull(marker.lineNumber, marker.vehicleNumber?.let { numberTemplate?.replace("%s", it) }).joinToString(" | ")
		val now = System.currentTimeMillis()
		return point(vehicle.position(now)) {
			set("selected", isSelected)
			set("opacity", if (input.dimsOthers && !isSelected) DIMMED_OPACITY else 1f)
			set("stack", if (isSelected) Int.MAX_VALUE else marker.rank)
			set("dot", DotImage(marker.colors, isSelected))
			vehicle.bearing(now)?.let {
				set("bearing", it)
				set("arrow", ArrowImage(marker.colors, isSelected))
			}
			if (isSelected) set("glow", GlowImage(marker.colors))
			if (text.isNotEmpty()) label(TagImage(text, marker.colors, canvas.typeface), order = -marker.rank)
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
					set("fill", css(marker.colors.background))
					set("stroke", css(marker.colors.foreground))
				}
			},
		)
	}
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

private data class DotImage(private val colors: LineColors, private val isSelected: Boolean) : VehicleImage(24f, isSelected) {
	override fun drawVehicle(canvas: Canvas) {
		canvas.drawCircle(12f, 12f, 8.75f, fill(colors.foreground).apply { setShadowLayer(1.5f, 0f, 0.5f, shadowColor) })
		canvas.drawCircle(12f, 12f, 6.25f, fill(colors.background))
	}
}

private data class GlowImage(private val colors: LineColors) : VehicleImage(24f, isSelected = true) {
	override fun drawVehicle(canvas: Canvas) = glow(fill(colors.background)) { canvas.drawCircle(12f, 12f, 8.75f, it) }
}

/**
 * Pointe tournée vers le nord, à faire pivoter autour du centre de l'image. Sa base, contour compris, tient dans le
 * disque du véhicule : ses coins n'en dépassent pas.
 */
private data class ArrowImage(private val colors: LineColors, private val isSelected: Boolean) : VehicleImage(44f, isSelected) {
	override fun drawVehicle(canvas: Canvas) {
		val path = Path().apply {
			moveTo(22f, 4.5f)
			lineTo(28.5f, 19.5f)
			lineTo(15.5f, 19.5f)
			close()
		}
		if (isSelected) glow(stroke(colors.background, 3f)) { canvas.drawPath(path, it) }
		canvas.drawPath(path, stroke(colors.foreground, 3f))
		canvas.drawPath(path, fill(colors.background))
		// Estompé, le disque laisserait voir la base de la pointe.
		canvas.drawCircle(22f, 22f, 8.25f, Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.CLEAR })
	}
}

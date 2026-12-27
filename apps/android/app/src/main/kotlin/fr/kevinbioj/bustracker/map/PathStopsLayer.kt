package fr.kevinbioj.bustracker.map

import android.graphics.Canvas
import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.journeys.CallStatus
import fr.kevinbioj.bustracker.support.Hue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.linear
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.zoom
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.iconSize

/** Arrêts posés sur un tracé : ceux d'une course, ou les stations des lignes filtrées. */
internal class PathStopsLayer(private val source: String, private val canvas: MapCanvas) {
	private companion object {
		/** Plus tôt pour un train, dont les gares sont espacées. */
		const val RAIL_LABELS_MIN_ZOOM = 11f
		const val LABELS_MIN_ZOOM = 14f
		const val SELECTED_SCALE = 1.5f

		/** À l'étroit entre les lignes d'un tronc commun, mais assez pour en couvrir toute la largeur. */
		const val NARROW_SCALE = 0.7f

		/** Vus de loin, les arrêts d'une ligne se toucheraient à leur taille normale. */
		const val FAR_SIZE = 0.5f
	}

	/** Ceux que la carte dessine, et qu'on peut donc toucher. */
	var shown: List<PathStop> = emptyList()
		private set

	val dots = icons(
		"$source-icons", source, "icon",
		iconRotate(get("angle")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP), iconOffset(get("shift")),
		iconSize(interpolate(linear(), zoom(), stop(10, get("farSize")), stop(14, 1f))),
	)
	val names = names("$source-labels", isSelected = false).apply { minZoom = LABELS_MIN_ZOOM }
	val selectedName = names("$source-selected-label", isSelected = true)

	private fun names(id: String, isSelected: Boolean) =
		labels(id, source, iconAnchor(Property.ICON_ANCHOR_TOP_LEFT), iconOffset(get("offset")), filter = eq(get("selected"), isSelected))

	init {
		canvas.addSource(source)
	}

	suspend fun runCalls(content: MapContent) = coroutineScope {
		launch { snapshotFlow { content.journey?.isRail == true }.collect(::nameFrom) }
		snapshotFlow { displayedCalls(content) }.collect(::show)
	}

	suspend fun runLines(content: MapContent, camera: MapCamera, bundle: () -> List<BundledLine>) = coroutineScope {
		launch { snapshotFlow { content.linePaths.let { lines -> lines.isNotEmpty() && lines.all { it.isRail } } }.collect(::nameFrom) }
		snapshotFlow { lineStopsInput(content, camera, bundle()) }.collectLatest { input ->
			show(withContext(Dispatchers.Default) { input?.let(::placeLineStops).orEmpty() })
		}
	}

	private fun nameFrom(isRail: Boolean) {
		names.minZoom = if (isRail) RAIL_LABELS_MIN_ZOOM else LABELS_MIN_ZOOM
	}

	private fun show(stops: List<PathStop>) {
		shown = stops
		canvas.show(source, stops.map(::feature))
	}

	private fun feature(stop: PathStop): MapCanvas.FeatureBuilder {
		val scale = if (stop.isSelected) SELECTED_SCALE else if (stop.isNarrow) NARROW_SCALE else 1f
		return point(stop.coordinate) {
			set("selected", stop.isSelected)
			set("icon", PathStopImage(stop.edge, stop.center, stop.status, stop.span, scale))
			set("angle", stop.angle)
			set("shift", stop.shiftX, stop.shiftY)
			// Entre deux lignes, l'écart à l'axe ne change pas avec le zoom : la taille non plus.
			set("farSize", if (stop.isNarrow || stop.isSelected) 1f else FAR_SIZE)
			label(TagImage(stop.name, stop.colors, canvas.typeface, alpha = 1f, isMuted = stop.status == CallStatus.SKIPPED), stop.order)
			set("offset", (if (stop.isSelected) 13f else 10f) + stop.span / 2, -8f)
		}
	}
}

/** Disque, étiré en pilule de [span] dp. Supprimé, un arrêt devient une croix ; ajouté, il passe au jaune. */
private data class PathStopImage(
	private val edge: Int, private val center: Int, private val status: CallStatus, private val span: Float, private val scale: Float,
) : MarkerImage() {
	override val width = 14 * scale + span
	override val height = 14 * scale

	override fun draw(canvas: Canvas) = when (status) {
		CallStatus.SCHEDULED -> drawPill(canvas, edge, center)
		CallStatus.UNSCHEDULED -> drawPill(canvas, Hue.WHITE, 0xFFCA8A04.toInt())
		CallStatus.SKIPPED -> {
			canvas.scale(scale, scale)
			for (paint in listOf(stroke(Hue.WHITE, 4.5f), stroke(Hue.BRIGHT_RED, 2.25f))) {
				canvas.drawLine(3.5f, 3.5f, 10.5f, 10.5f, paint)
				canvas.drawLine(10.5f, 3.5f, 3.5f, 10.5f, paint)
			}
		}
	}

	private fun drawPill(canvas: Canvas, edge: Int, center: Int) {
		for ((color, radius) in listOf(edge to 5.5f * scale, center to 4f * scale)) {
			val margin = 7 * scale - radius
			canvas.drawRoundRect(margin, margin, width - margin, height - margin, radius, radius, fill(color))
		}
	}
}

package fr.kevinbioj.bustracker.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.runtime.snapshotFlow
import androidx.core.graphics.PathParser
import androidx.core.graphics.withTranslation
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.VehicleType
import fr.kevinbioj.bustracker.support.Coordinate
import kotlin.math.ceil
import kotlin.math.max
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconSize
import org.maplibre.android.style.layers.SymbolLayer

const val STOPS_MIN_ZOOM = 14.0
private const val LABELS_MIN_ZOOM = 15f

/** Un cran plus tôt que sur le web : un écran de téléphone montre moins de terrain au même zoom. */
const val POINTS_MIN_ZOOM = 15.5

private const val MAXIMUM_BADGES = 5
private const val BADGE_SIZE = 9.5f
private const val BADGE_MARGIN = 2f

/** Celle de `line-badges.ts` (24 pour un texte de 13), ramenée à la taille du texte. */
private const val BADGE_MINIMUM_WIDTH = 17.5f
private const val BADGE_MAXIMUM_WIDTH = 80f
private const val SELECTED_SCALE = 1.3f

/** Station, ou quai au zoom le plus fort. */
internal data class DisplayedStop(
	val ref: String,
	val coordinate: Coordinate,
	val name: String,
	val mode: VehicleType,
	val lines: List<Line>,
	val isSelected: Boolean,
)

internal fun displayedStops(content: MapContent, settledZoom: Double?): List<DisplayedStop> {
	val zoom = settledZoom ?: return emptyList()
	val selection = content.selectedStop
	val selectedArea = selection?.stop?.ref ?: selection?.ref
	val showsPoints = zoom >= POINTS_MIN_ZOOM

	val stops = if (zoom < STOPS_MIN_ZOOM) emptyList() else content.stops.flatMap { stop ->
		val points = stop.stopPoints.orEmpty().takeIf { showsPoints || content.isLineFiltered }.orEmpty()
		if (points.isEmpty()) {
			listOf(DisplayedStop(stop.ref, Coordinate(stop.latitude, stop.longitude), stop.name, stop.mode, emptyList(), selectedArea == stop.ref))
		} else {
			points.map { point ->
				val name = point.name ?: stop.name
				DisplayedStop(
					ref = point.ref,
					coordinate = Coordinate(point.latitude, point.longitude),
					name = point.platformCode?.let { "$name ($it)" } ?: name,
					mode = point.mode ?: stop.mode,
					lines = if (showsPoints) content.lines(point) else emptyList(),
					isSelected = point.ref == selection?.pointRef || point.ref == selection?.ref ||
						selection?.pointRef == null && selectedArea == stop.ref,
				)
			}
		}
	}
	val selected = selection?.stop
	if (selected == null || stops.any { it.isSelected }) return stops
	// L'arrêt consulté reste repérable à tout zoom.
	val point = selected.stopPoints.firstOrNull { it.ref == selection.pointRef }
	return stops + DisplayedStop(
		ref = point?.ref ?: selected.ref,
		coordinate = Coordinate(point?.latitude ?: selected.latitude, point?.longitude ?: selected.longitude),
		name = point?.name ?: selected.name,
		mode = selected.mode,
		lines = emptyList(),
		isSelected = true,
	)
}

internal class StopsLayer(private val content: MapContent, private val canvas: MapCanvas, private val camera: MapCamera) {
	private companion object {
		const val SOURCE = "bt-stops"
	}

	private val isSelected = eq(get("selected"), true)
	private val isOther = eq(get("selected"), false)

	val names = names("$SOURCE-labels").withFilter(isOther).apply { minZoom = LABELS_MIN_ZOOM }

	/** Toujours dessinées, les plaques comptent comme obstacles : le nom du voisin ne les recouvre pas. */
	val signs = signs("$SOURCE-icons", scale = 1f).withProperties(iconIgnorePlacement(false)).withFilter(isOther)
	val selectedSign = signs("$SOURCE-selected", SELECTED_SCALE).withFilter(isSelected)
	val selectedName = names("$SOURCE-selected-label").withFilter(isSelected)

	private fun signs(id: String, scale: Float): SymbolLayer = icons(
		id, SOURCE, "icon", iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconOffset(arrayOf(0f, StopSignImage.TIP_MARGIN)), iconSize(scale),
	)

	private fun names(id: String): SymbolLayer =
		labels(id, SOURCE, iconAnchor(Property.ICON_ANCHOR_TOP_LEFT), iconOffset(get("offset")))

	init {
		canvas.addSource(SOURCE)
	}

	suspend fun run() {
		snapshotFlow { displayedStops(content, camera.viewport?.zoom) }.collect { stops ->
			canvas.show(SOURCE, stops.map(::feature))
		}
	}

	private fun feature(stop: DisplayedStop): MapCanvas.FeatureBuilder {
		val name = StopNameImage(stop.name, badges(stop.lines), content.appearance.isDark)
		val scale = if (stop.isSelected) SELECTED_SCALE else 1f
		return point(stop.coordinate) {
			set("selected", stop.isSelected)
			set("order", 0)
			set("icon", StopSignImage(stop.mode, stop.isSelected))
			set("label", name)
			// Le nom part du bord droit de la plaque et se centre face à elle.
			set("offset", StopSignImage.rightEdge(scale), StopSignImage.plateCenter(scale) - name.nameHeight / 2)
		}
	}

	private fun badges(lines: List<Line>): List<TagImage> {
		val sorted = lines.filter { it.isActive }.sortedWith(Line.order)
		val badges = sorted.take(MAXIMUM_BADGES).map { badge(fitted(it.number), it.colors) }
		val surplus = sorted.size - MAXIMUM_BADGES
		return if (surplus > 0) badges + badge("+$surplus", LineColors("E5E5E5", "262626")) else badges
	}

	private fun badge(text: String, colors: LineColors) =
		TagImage(text, colors.fill, colors.stroke, alpha = 1f, size = BADGE_SIZE, margin = BADGE_MARGIN, minimumWidth = BADGE_MINIMUM_WIDTH)

	private val badgePaint = TextPaint().apply {
		typeface = markerTypeface
		textSize = BADGE_SIZE
	}

	/** Le nom complet d'une ligne peut être très long : au-delà, il est coupé. */
	private fun fitted(text: String): String = TextUtils.ellipsize(text, badgePaint, BADGE_MAXIMUM_WIDTH, TextUtils.TruncateAt.END).toString()
}

/** Plaque sur sa hampe : la pointe, en bas au centre, marque l'emplacement exact de l'arrêt. */
internal data class StopSignImage(private val mode: VehicleType, private val isSelected: Boolean) : MarkerImage() {
	companion object {
		private const val HEIGHT = 32f
		private const val PLATE_CENTER_Y = 12f

		/** Vide laissé sous la pointe. */
		const val TIP_MARGIN = 1f

		/** Centre de la plaque, relatif à l'arrêt : c'est là qu'on le touche, et face à lui que s'écrit son nom. */
		fun plateCenter(scale: Float) = TIP_MARGIN - (HEIGHT - PLATE_CENTER_Y) * scale

		fun rightEdge(scale: Float) = 2 + 11 * scale
	}

	override val width = 24f
	override val height = HEIGHT

	override fun draw(canvas: Canvas) {
		val color = if (isSelected) 0xFF8B1A4B.toInt() else 0xFF1E2A4A.toInt()
		canvas.drawLine(12f, 20f, 12f, 30f, stroke(Color.WHITE, 3.5f))
		canvas.drawLine(12f, 20f, 12f, 30f, stroke(color, 1.75f))
		canvas.drawRoundRect(2f, 2f, 22f, 22f, 5f, 5f, fill(Color.WHITE).apply { setShadowLayer(2f, 0f, 0.5f, shadowColor) })
		canvas.drawRoundRect(3.25f, 3.25f, 20.75f, 20.75f, 4f, 4f, fill(color))
		when (mode) {
			VehicleType.SUBWAY -> drawLetter(canvas)
			VehicleType.RAIL, VehicleType.TRAMWAY, VehicleType.FUNICULAR -> drawGlyph(canvas, trainGlyph)
			else -> drawGlyph(canvas, busGlyph)
		}
	}

	/** Le « M » de `stop-icon.ts`, à l'échelle d'une plaque de 20 points au lieu de 18. */
	private fun drawLetter(canvas: Canvas) = canvas.withTranslation(12f, PLATE_CENTER_Y) {
		scale(20 / 18f, 20 / 18f)
		val letter = Path().apply {
			moveTo(-3.7f, 4f)
			lineTo(-3.7f, -4.5f)
			lineTo(0f, 2.5f)
			lineTo(3.7f, -4.5f)
			lineTo(3.7f, 4f)
		}
		drawPath(letter, stroke(Color.WHITE, 1.9f))
	}

	private fun drawGlyph(canvas: Canvas, glyph: Path) = canvas.withTranslation(5.4f, 5.4f) {
		scale(0.55f, 0.55f)
		drawPath(glyph, fill(Color.WHITE))
	}
}

private fun glyph(data: String) = PathParser.createPathFromPathData(data).apply { fillType = Path.FillType.EVEN_ODD }

// Pictogrammes « directions_bus » et « directions_subway » de Material.
private val busGlyph by lazy {
	glyph(
		"M4,16c0,.88 .39,1.67 1,2.22V20c0,.55 .45,1 1,1h1c.55,0 1,-.45 1,-1v-1h8v1c0,.55 .45,1 1,1h1c.55,0 1,-.45 1,-1v-1.78" +
			"c.61,-.55 1,-1.34 1,-2.22V6c0,-3.5 -3.58,-4 -8,-4s-8,.5 -8,4v10zM7.5,17c-.83,0 -1.5,-.67 -1.5,-1.5S6.67,14 7.5,14" +
			"s1.5,.67 1.5,1.5S8.33,17 7.5,17zM16.5,17c-.83,0 -1.5,-.67 -1.5,-1.5s.67,-1.5 1.5,-1.5 1.5,.67 1.5,1.5 -.67,1.5 -1.5,1.5z" +
			"M18,11H6V6h12v5z",
	)
}
private val trainGlyph by lazy {
	glyph(
		"M12,2c-4.42,0 -8,.5 -8,4v9.5C4,17.43 5.57,19 7.5,19L6,20.5v.5h12v-.5L16.5,19c1.93,0 3.5,-1.57 3.5,-3.5V6c0,-3.5 -3.58,-4 -8,-4z" +
			"M7.5,17c-.83,0 -1.5,-.67 -1.5,-1.5S6.67,14 7.5,14s1.5,.67 1.5,1.5S8.33,17 7.5,17zM11,10H6V6h5v4z" +
			"M16.5,17c-.83,0 -1.5,-.67 -1.5,-1.5s.67,-1.5 1.5,-1.5 1.5,.67 1.5,1.5 -.67,1.5 -1.5,1.5zM18,10h-5V6h5v4z",
	)
}

/** Nom de l'arrêt, détouré pour rester lisible, et lignes qui le desservent. */
internal data class StopNameImage(private val text: String, private val badges: List<TagImage>, private val isDark: Boolean) : MarkerImage() {
	private companion object {
		const val MARGIN = 3f
		const val PADDING = 2f
		const val GAP = 2f
		const val MAXIMUM_WIDTH = 130
	}

	private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
		typeface = markerTypeface
		textSize = 11.5f
		strokeWidth = 3f
		strokeJoin = Paint.Join.ROUND
	}
	private val layout: StaticLayout = StaticLayout.Builder.obtain(text, 0, text.length, paint, MAXIMUM_WIDTH)
		.setAlignment(Layout.Alignment.ALIGN_NORMAL)
		.setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
		.setIncludePad(false)
		.build()

	/** Hauteur du nom seul, sans les lignes. */
	val nameHeight = layout.height + 2 * PADDING
	override val width by lazy {
		max((0..<layout.lineCount).maxOf { ceil(layout.getLineWidth(it)) }, badges.sumOf { (it.width + GAP).toDouble() }.toFloat()) + 2 * MARGIN
	}
	override val height by lazy { nameHeight + (badges.maxOfOrNull { it.height + GAP } ?: 0f) }

	override fun draw(canvas: Canvas) {
		canvas.withTranslation(MARGIN, PADDING) {
			paint.style = Paint.Style.STROKE
			paint.color = if (isDark) 0xFF1E2A4A.toInt() else Color.WHITE
			layout.draw(this)
			paint.style = Paint.Style.FILL
			paint.color = if (isDark) 0xFFF1F4FA.toInt() else 0xFF1E2A4A.toInt()
			layout.draw(this)
		}
		var x = MARGIN
		for (badge in badges) {
			canvas.withTranslation(x, nameHeight) { badge.draw(this) }
			x += badge.width + GAP
		}
	}
}

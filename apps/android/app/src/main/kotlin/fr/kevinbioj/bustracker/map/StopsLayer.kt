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
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.stops.StopMarker
import fr.kevinbioj.bustracker.stops.StopPoint
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Drawing
import fr.kevinbioj.bustracker.support.Hue
import fr.kevinbioj.bustracker.support.LineColors
import fr.kevinbioj.bustracker.support.busDrawing
import fr.kevinbioj.bustracker.support.cableCarDrawing
import fr.kevinbioj.bustracker.support.tramDrawing
import kotlin.math.ceil
import kotlin.math.max
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconSize
import org.maplibre.android.style.layers.SymbolLayer

private const val STOPS_MIN_ZOOM = 14.0
private const val LABELS_MIN_ZOOM = 15f

/** Un cran plus tôt que sur le web : un écran de téléphone montre moins de terrain au même zoom. */
private const val POINTS_MIN_ZOOM = 15.5

private const val MAXIMUM_BADGES = 5
private const val BADGE_SIZE = 9.5f
private const val BADGE_MARGIN = 2f

/** Celle de `line-badges.ts` (24 pour un texte de 13), ramenée à la taille du texte. */
private const val BADGE_MINIMUM_WIDTH = 17.5f
private const val BADGE_MAXIMUM_WIDTH = 80f
private const val SELECTED_SCALE = 1.3f
private const val NAVY = 0xFF1E2A4A.toInt()

/** Jusqu'où les arrêts se détaillent à ce zoom. Filtrée par ligne, la carte a la place de montrer les quais plus tôt. */
enum class StopDetail {
	NONE, STATIONS, POINTS;

	companion object {
		fun shown(zoom: Double, isLineFiltered: Boolean) = at(zoom, POINTS_MIN_ZOOM, isLineFiltered)

		/** Les quais se chargent un peu avant le zoom qui les montre. */
		fun loaded(zoom: Double, isLineFiltered: Boolean) = at(zoom, POINTS_MIN_ZOOM - 0.5, isLineFiltered)

		private fun at(zoom: Double, pointsZoom: Double, isLineFiltered: Boolean) = when {
			zoom < STOPS_MIN_ZOOM -> NONE
			isLineFiltered || zoom >= pointsZoom -> POINTS
			else -> STATIONS
		}
	}
}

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
	val selectedRef = content.selectedStop?.ref
	val board = content.selectedStop?.board
	val selectedArea = board?.stop?.ref ?: selectedRef
	val selectedPoint = board?.stopPoint?.ref

	fun station(stop: StopMarker) =
		DisplayedStop(stop.ref, stop.coordinate, stop.name, stop.mode, emptyList(), isSelected = stop.ref == selectedArea)

	fun point(point: StopPoint, stop: StopMarker): DisplayedStop {
		val name = point.name ?: stop.name
		return DisplayedStop(
			ref = point.ref,
			coordinate = point.coordinate,
			name = point.platformCode?.let { "$name ($it)" } ?: name,
			mode = point.mode ?: stop.mode,
			lines = if (zoom >= POINTS_MIN_ZOOM) content.lines(point) else emptyList(),
			isSelected = point.ref == selectedPoint || point.ref == selectedRef || selectedPoint == null && stop.ref == selectedArea,
		)
	}

	val detail = StopDetail.shown(zoom, content.isLineFiltered)
	val stops = if (detail == StopDetail.NONE) emptyList() else content.stops.flatMap { stop ->
		if (detail == StopDetail.STATIONS || stop.stopPoints.isEmpty()) listOf(station(stop)) else stop.stopPoints.map { point(it, stop) }
	}
	if (board == null || stops.any { it.isSelected }) return stops
	// L'arrêt consulté reste repérable à tout zoom.
	return stops + DisplayedStop(
		ref = selectedPoint ?: board.stop.ref,
		coordinate = board.coordinate,
		name = board.name,
		mode = board.stop.mode,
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

	val names = names("$SOURCE-labels", isOther).apply { minZoom = LABELS_MIN_ZOOM }

	/** Toujours dessinées, les plaques comptent comme obstacles : le nom du voisin ne les recouvre pas. */
	val signs = signs("$SOURCE-icons", scale = 1f, isOther).withProperties(iconIgnorePlacement(false))
	val selectedSign = signs("$SOURCE-selected", SELECTED_SCALE, isSelected)
	val selectedName = names("$SOURCE-selected-label", isSelected)

	private fun signs(id: String, scale: Float, filter: Expression): SymbolLayer = icons(
		id, SOURCE, "icon", iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconOffset(arrayOf(0f, StopSignImage.TIP_MARGIN)), iconSize(scale), filter = filter,
	)

	private fun names(id: String, filter: Expression): SymbolLayer =
		labels(id, SOURCE, iconAnchor(Property.ICON_ANCHOR_TOP_LEFT), iconOffset(get("offset")), filter = filter)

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
		return if (surplus > 0) badges + badge("+$surplus", LineColors(fill = "E5E5E5", text = "262626")) else badges
	}

	private fun badge(text: String, colors: LineColors) =
		TagImage(text, colors, alpha = 1f, size = BADGE_SIZE, margin = BADGE_MARGIN, minimumWidth = BADGE_MINIMUM_WIDTH)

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
		private const val GLYPH_SIZE = 13.5f

		/** Vide laissé sous la pointe. */
		const val TIP_MARGIN = 1f

		/** Centre de la plaque, relatif à l'arrêt : c'est là qu'on le touche, et face à lui que s'écrit son nom. */
		fun plateCenter(scale: Float) = TIP_MARGIN - (HEIGHT - PLATE_CENTER_Y) * scale

		fun rightEdge(scale: Float) = 2 + 11 * scale
	}

	override val width = 24f
	override val height = HEIGHT

	override fun draw(canvas: Canvas) {
		val color = if (isSelected) Hue.BRANDING else NAVY
		canvas.drawLine(12f, 20f, 12f, 30f, stroke(Color.WHITE, 3.5f))
		canvas.drawLine(12f, 20f, 12f, 30f, stroke(color, 1.75f))
		canvas.drawRoundRect(2f, 2f, 22f, 22f, 5f, 5f, fill(Color.WHITE).apply { setShadowLayer(2f, 0f, 0.5f, shadowColor) })
		canvas.drawRoundRect(3.25f, 3.25f, 20.75f, 20.75f, 4f, 4f, fill(color))
		when (mode) {
			VehicleType.SUBWAY -> drawLetter(canvas)
			VehicleType.RAIL, VehicleType.TRAMWAY -> draw(canvas, tramDrawing)
			VehicleType.FUNICULAR -> draw(canvas, cableCarDrawing)
			else -> draw(canvas, busDrawing)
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

	private fun draw(canvas: Canvas, drawing: Drawing) = canvas.withTranslation(12 - GLYPH_SIZE / 2, PLATE_CENTER_Y - GLYPH_SIZE / 2) {
		scale(GLYPH_SIZE / Drawing.GRID, GLYPH_SIZE / Drawing.GRID)
		for (path in drawing.fills) {
			drawPath(PathParser.createPathFromPathData(path).apply { fillType = Path.FillType.EVEN_ODD }, fill(Color.WHITE))
		}
		if (drawing.lines.isNotEmpty()) drawPath(PathParser.createPathFromPathData(drawing.lines), stroke(Color.WHITE, Drawing.LINE_WIDTH))
	}
}

/** Nom de l'arrêt, détouré pour rester lisible, et lignes qui le desservent. */
private data class StopNameImage(private val text: String, private val badges: List<TagImage>, private val isDark: Boolean) : MarkerImage() {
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

	val nameHeight = layout.height + 2 * PADDING
	override val width by lazy {
		max((0..<layout.lineCount).maxOf { ceil(layout.getLineWidth(it)) }, badges.sumOf { (it.width + GAP).toDouble() }.toFloat()) + 2 * MARGIN
	}
	override val height by lazy { nameHeight + (badges.maxOfOrNull { it.height + GAP } ?: 0f) }

	override fun draw(canvas: Canvas) {
		canvas.withTranslation(MARGIN, PADDING) {
			paint.style = Paint.Style.STROKE
			paint.color = if (isDark) NAVY else Color.WHITE
			layout.draw(this)
			paint.style = Paint.Style.FILL
			paint.color = if (isDark) 0xFFF1F4FA.toInt() else NAVY
			layout.draw(this)
		}
		var x = MARGIN
		for (badge in badges) {
			canvas.withTranslation(x, nameHeight) { badge.draw(this) }
			x += badge.width + GAP
		}
	}
}

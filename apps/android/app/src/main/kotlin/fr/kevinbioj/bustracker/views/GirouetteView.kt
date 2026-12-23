package fr.kevinbioj.bustracker.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.graphics.withClip
import fr.kevinbioj.bustracker.data.Girouette
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.support.parseHex
import fr.kevinbioj.bustracker.ui.GirouettePane
import kotlin.math.max
import kotlinx.coroutines.delay

/**
 * Afficheur de destination, d'après `girouette.tsx`. Tout se calcule dans l'unité de la matrice (une diode), et
 * l'état affiché ne dépend que du temps écoulé.
 */
@Composable
fun GirouetteView(girouette: Girouette) {
	val context = LocalContext.current
	val dimensions = girouette.dimensions ?: Girouette.Dimensions()
	val renderer = remember(girouette) { GirouetteRenderer(context, girouette) }
	val scrolls = girouette.routeNumber?.scroll == true ||
		girouette.pages.orEmpty().any { page -> page is Girouette.Page.Lines && page.lines.any { it.scroll } }
	val start = remember { System.nanoTime() }
	val elapsed by produceState(0.0, scrolls) {
		while (true) {
			if (scrolls) withFrameNanos { } else delay(250)
			value = (System.nanoTime() - start) / 1e9
		}
	}
	val text = remember(girouette) {
		val pages = girouette.pages.orEmpty().map { page ->
			if (page is Girouette.Page.Lines) page.lines.joinToString(" ") { it.text } else ""
		}
		(listOf(girouette.routeNumber?.text.orEmpty()) + pages).joinToString(" ")
	}
	Canvas(
		Modifier.fillMaxWidth()
			.aspectRatio(((dimensions.rnWidth + dimensions.destinationWidth) / dimensions.height).toFloat())
			.semantics { contentDescription = text },
	) {
		drawIntoCanvas { renderer.draw(it.nativeCanvas, size.width, size.height, elapsed) }
	}
}

/** Girouette par défaut d'une course sans girouette personnalisée, d'après `vehicle-girouette.tsx`. */
fun automaticGirouette(line: Line?, destination: String): Girouette {
	val routeNumber = line?.let {
		val number = it.shortNumber
		val outline = when {
			it.textColor?.uppercase() == "FFFFFF" && it.color != null -> "000000"
			it.textColor == null && it.color == null -> null
			else -> "FFFFFF"
		}
		Girouette.RouteNumber(
			text = number,
			font = if (number.length <= 3) "1508SUPX" else "1407SUPX",
			scroll = number.length >= 5,
			spacing = if (number.length >= 4) 0.0 else 1.0,
			backgroundColor = it.color,
			outlineColor = outline,
			textColor = it.textColor,
		)
	}
	val font = if (destination.length <= 17) "1508SUPX" else if (destination.length <= 20) "1507SUPX" else "1407SUPX"
	val text = Girouette.TextLine(text = destination, font = font, scroll = destination.length >= 23)
	return Girouette(routeNumber = routeNumber, pages = listOf(Girouette.Page.Lines(listOf(text))))
}

private class GirouetteRenderer(private val context: Context, private val girouette: Girouette) {
	private class FontMetrics(val height: Float, val spacing: Float, val hasExtraSpacing: Boolean = false)

	private class PreparedLine(
		val line: Girouette.TextLine, val font: String, val height: Float, val spacing: Float, val duration: Double,
	)

	private companion object {
		val fonts = mapOf(
			"0808B2E1" to FontMetrics(8f, 1f),
			"1310C2E1" to FontMetrics(13f, 2f),
			"1508C2E1" to FontMetrics(15f, 2f),
			"1510N2E1" to FontMetrics(15f, 2f),
			"1513B3E1" to FontMetrics(15f, 2f),
			"0505SUPX" to FontMetrics(5f, 1f, true),
			"1107SUPX" to FontMetrics(11f, 1f, true),
			"1407SUPX" to FontMetrics(14f, 1f, true),
			"1507SUPX" to FontMetrics(15f, 1f, true),
			"1508SUPX" to FontMetrics(15f, 1f, true),
			"1710SUPX" to FontMetrics(17f, 2f, true),
			"14LUPLAN" to FontMetrics(14f, 1f),
			"LUMIPLAN-2" to FontMetrics(8f, 1f),
			"LUMIPLAN-A" to FontMetrics(16f, 1f),
			"DUHAMEL-24-22-2" to FontMetrics(22f, 2f),
			"METRO" to FontMetrics(16f, 0f),
			"1510N2E1-TCAR" to FontMetrics(15f, 2f),
			"1513B3E1-TCAR" to FontMetrics(15f, 2f),
			"17SYMBOLS" to FontMetrics(17f, 2f),
		)
		val typefaces = HashMap<String, Typeface>()
		val PANE = GirouettePane.toArgb()
		const val SCROLL_SPEED = 50.0
		const val STATIC_PAGE_DURATION = 3.0
		const val DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz"

		/** Le saut de ligne est saisi littéralement, « \n », par les contributeurs. */
		fun split(text: String) = text.split("\\n")
	}

	private val dimensions = girouette.dimensions ?: Girouette.Dimensions()
	private val led = if (girouette.ledColor == "YELLOW") 0xFFFF8000.toInt() else 0xFFF2FBFF.toInt()
	private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
	private val pixel = Paint()
	private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)

	private fun typeface(name: String) = typefaces.getOrPut(name) {
		runCatching { Typeface.createFromAsset(context.assets, "$name.ttf") }.getOrDefault(Typeface.MONOSPACE)
	}

	fun draw(canvas: Canvas, width: Float, height: Float, elapsed: Double) {
		val unit = width / (dimensions.rnWidth + dimensions.destinationWidth).toFloat()
		canvas.drawRect(0f, 0f, width, height, fill.apply { color = PANE })
		girouette.routeNumber?.takeIf { dimensions.rnWidth > 0 }?.let { drawRouteNumber(it, canvas, unit, elapsed) }
		drawPages(canvas, unit, elapsed)
	}

	private fun isLit(flash: Boolean, elapsed: Double) = !flash || elapsed % 1.25 < 0.625

	private fun drawRouteNumber(routeNumber: Girouette.RouteNumber, canvas: Canvas, unit: Float, elapsed: Double) {
		val area = RectF(0f, 0f, dimensions.rnWidth.toFloat() * unit, dimensions.height.toFloat() * unit)
		canvas.withClip(area) {
			fill.color = parseHex(routeNumber.backgroundColor) ?: PANE
			val half = routeNumber.halfPattern
			// Le demi-fond alterne avec le fond plein ; il se colore du côté opposé à celui qui le nomme.
			if (half != null && elapsed % 3 >= 1.5) {
				val (w, h) = area.right to area.bottom
				val corners = when (half) {
					"tl" -> listOf(w to 0f, w to h, 0f to h)
					"tr" -> listOf(0f to 0f, 0f to h, w to h)
					"bl" -> listOf(0f to 0f, w to 0f, w to h)
					"br" -> listOf(0f to 0f, w to 0f, 0f to h)
					else -> emptyList()
				}
				val path = Path()
				corners.forEachIndexed { index, (x, y) -> if (index == 0) path.moveTo(x, y) else path.lineTo(x, y) }
				path.close()
				drawPath(path, fill)
			} else {
				drawRect(area, fill)
			}
			if (!isLit(routeNumber.flash, elapsed)) return@withClip
			if (routeNumber.bitmap != null) {
				drawBitmap(routeNumber.bitmap, this, 0f, unit)
				return@withClip
			}

			val name = routeNumber.font?.takeIf { it in fonts } ?: "1513B3E1"
			val metrics = fonts.getValue(name)
			val extra = if (metrics.hasExtraSpacing && routeNumber.outlineColor != null) 2f else 0f
			val height = metrics.height * unit
			val top = (area.height() - height) / 2
			drawText(
				routeNumber.text, name, height, spacing = ((routeNumber.spacing?.toFloat() ?: metrics.spacing) + extra) * unit,
				color = parseHex(routeNumber.textColor) ?: led, outline = parseHex(routeNumber.outlineColor),
				rect = RectF(0f, top, area.right, top + height), canvas = this, unit = unit,
				scrollTime = elapsed.takeIf { routeNumber.scroll }, speedRatio = 0.5,
			)
		}
	}

	private fun drawPages(canvas: Canvas, unit: Float, elapsed: Double) {
		val pages = girouette.pages?.takeIf { it.isNotEmpty() } ?: return
		val left = dimensions.rnWidth.toFloat() * unit
		val area = RectF(left, 0f, left + dimensions.destinationWidth.toFloat() * unit, dimensions.height.toFloat() * unit)

		// Une page reste affichée au moins le temps que sa ligne la plus longue ait défilé en entier.
		val prepared = pages.map { prepare(it, area.width(), unit) }
		val durations = prepared.map { lines -> max(STATIC_PAGE_DURATION, lines.maxOfOrNull { it.duration } ?: 0.0) }
		var time = if (pages.size > 1) elapsed % durations.sum() else elapsed
		var index = 0
		while (index < pages.size - 1 && time >= durations[index]) {
			time -= durations[index]
			index++
		}

		canvas.withClip(area) {
			val page = pages[index]
			if (page is Girouette.Page.Image) {
				if (isLit(page.flash, elapsed)) drawBitmap(page.bitmap, this, area.left, unit)
				return@withClip
			}
			val lines = prepared[index]
			lines.forEachIndexed { position, item ->
				if (!isLit(item.line.flash, elapsed)) return@forEachIndexed
				val free = area.height() - item.height
				val top = if (lines.size == 1) free / 2 else free * position / (lines.size - 1)
				val rect = RectF(area.left, top, area.right, top + item.height)
				val isInverted = item.line.inverted
				if (isInverted) drawRect(rect, fill.apply { color = Color.WHITE })
				drawText(
					item.line.text, item.font, item.height, item.spacing, color = if (isInverted) Color.BLACK else led, outline = null,
					rect = rect, canvas = this, unit = unit, scrollTime = time.takeIf { item.line.scroll }, speedRatio = 1.0,
				)
			}
		}
	}

	private fun prepare(page: Girouette.Page, width: Float, unit: Float): List<PreparedLine> {
		if (page !is Girouette.Page.Lines) return emptyList()
		return page.lines.map { line ->
			val name = line.font?.takeIf { it in fonts } ?: if (page.lines.size == 1) "1513B3E1" else "0808B2E1"
			val metrics = fonts.getValue(name)
			val height = metrics.height * unit
			val spacing = (line.spacing?.toFloat() ?: metrics.spacing) * unit
			val duration = if (line.scroll) {
				useFont(name, height)
				(width + split(line.text).maxOf { measure(it, spacing) }) / (SCROLL_SPEED * unit)
			} else {
				0.0
			}
			PreparedLine(line, name, height, spacing, duration)
		}
	}

	private fun useFont(name: String, height: Float) {
		text.typeface = typeface(name)
		text.textSize = height
	}

	private fun glyphs(row: String): List<String> = buildList {
		var index = 0
		while (index < row.length) {
			val next = row.offsetByCodePoints(index, 1)
			add(row.substring(index, next))
			index = next
		}
	}

	/** L'espacement suit chaque caractère, le dernier compris. */
	private fun measure(row: String, spacing: Float): Float =
		glyphs(row).sumOf { (text.measureText(it) + spacing).toDouble() }.toFloat()

	private fun drawText(
		value: String, font: String, height: Float, spacing: Float, color: Int, outline: Int?, rect: RectF, canvas: Canvas,
		unit: Float, scrollTime: Double?, speedRatio: Double,
	) {
		useFont(font, height)
		val metrics = text.fontMetrics
		val rows = split(value)
		rows.forEachIndexed { index, row ->
			val width = measure(row, spacing)
			val left = if (scrollTime != null) {
				val distance = rect.width() + width
				val progress = (scrollTime / (distance / (SCROLL_SPEED * speedRatio * unit))) % 1
				rect.right - distance * progress.toFloat()
			} else {
				rect.left + spacing + (rect.width() - spacing - width) / 2
			}
			val top = rect.top + (index - (rows.size - 1) / 2f) * height
			val baseline = top + (height - (metrics.descent - metrics.ascent)) / 2 - metrics.ascent

			// Caractère par caractère : l'interlettrage d'Android se compte en cadratins et se répartit autrement.
			fun stamp(tint: Int, dx: Float = 0f, dy: Float = 0f) {
				text.color = tint
				var x = left + dx
				for (glyph in glyphs(row)) {
					canvas.drawText(glyph, x, baseline + dy, text)
					x += text.measureText(glyph) + spacing
				}
			}
			if (outline != null) {
				stamp(outline, dx = unit)
				stamp(outline, dx = -unit)
				stamp(outline, dy = unit)
				stamp(outline, dy = -unit)
			}
			stamp(color)
		}
	}

	private fun drawBitmap(bitmap: Girouette.Bitmap, canvas: Canvas, left: Float, unit: Float) {
		val colors = bitmap.palette.map { if (it == "led") led else parseHex(it) ?: led }
		bitmap.rows.forEachIndexed { y, row ->
			row.forEachIndexed { x, digit ->
				val color = if (digit == '.') null else colors.getOrNull(DIGITS.indexOf(digit))
				if (color != null) {
					pixel.color = color
					canvas.drawRect(left + x * unit, y * unit, left + (x + 1) * unit + 0.1f, (y + 1) * unit + 0.1f, pixel)
				}
			}
		}
	}
}

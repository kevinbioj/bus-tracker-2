package fr.kevinbioj.bustracker.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.withTranslation
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.catalog.PillMetrics
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.stops.accent
import fr.kevinbioj.bustracker.support.Hue
import fr.kevinbioj.bustracker.support.Sketch
import fr.kevinbioj.bustracker.support.fill
import fr.kevinbioj.bustracker.support.stroke
import fr.kevinbioj.bustracker.ui.darkPalette
import fr.kevinbioj.bustracker.ui.lightPalette
import kotlin.math.max
import kotlin.math.min

class WidgetColors(isDark: Boolean) {
	val label = if (isDark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
	val secondary = if (isDark) 0x99EBEBF5.toInt() else 0x993C3C43.toInt()
	val background = if (isDark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
	val platform = if (isDark) 0xD9FFFFFF.toInt() else 0xD9000000.toInt()
	private val palette = if (isDark) darkPalette else lightPalette
	val doubtful = palette.doubtful.toArgb()

	fun accent(departure: Departure): Int = departure.accent(palette, neutral = Color(label)).toArgb()
}

class WidgetFonts(context: Context) {
	val regular: Typeface = context.resources.getFont(R.font.achemine_regular)
	val bold: Typeface = context.resources.getFont(R.font.achemine_bold)
	val code: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
}

class TextPiece(
	text: String, font: Typeface, size: Float, color: Int, maxWidth: Float = Float.MAX_VALUE, minimumScale: Float = 1f,
	private val isStruck: Boolean = false,
) : Sketch() {
	private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
		typeface = font
		textSize = size
		this.color = color
	}

	init {
		val natural = paint.measureText(text)
		if (natural > maxWidth) paint.textSize = size * max(minimumScale, maxWidth / natural)
	}

	private val shown = when {
		paint.measureText(text) <= maxWidth + TOLERANCE -> text
		else -> TextUtils.ellipsize(text, paint, max(0f, maxWidth), TextUtils.TruncateAt.END).toString()
	}
	override val width = paint.measureText(shown)
	override val height = paint.fontMetrics.run { descent - ascent + leading }

	override fun draw(canvas: Canvas) {
		val metrics = paint.fontMetrics
		val baseline = metrics.leading / 2 - metrics.ascent
		canvas.drawText(shown, 0f, baseline, paint)
		if (isStruck) {
			val y = baseline - paint.textSize * STRIKE_HEIGHT
			canvas.drawLine(0f, y, width, y, stroke(paint.color, paint.textSize * STRIKE_THICKNESS))
		}
	}

	private companion object {
		const val TOLERANCE = 0.5f
		const val STRIKE_HEIGHT = 0.27f
		const val STRIKE_THICKNESS = 0.08f
	}
}

class ParagraphPiece(text: String, font: Typeface, size: Float, color: Int, maxWidth: Float) : Sketch() {
	private val layout: StaticLayout = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).run {
		typeface = font
		textSize = size
		this.color = color
		StaticLayout.Builder.obtain(text, 0, text.length, this, max(1, maxWidth.toInt()))
			.setAlignment(Layout.Alignment.ALIGN_CENTER)
			.setIncludePad(false)
			.build()
	}
	override val width = layout.width.toFloat()
	override val height = layout.height.toFloat()

	override fun draw(canvas: Canvas) = layout.draw(canvas)
}

class LinePiece(line: PicturedLine, override val height: Float, maxWidth: Float, font: Typeface) : Sketch() {
	private val picture = line.picture
	private val metrics = PillMetrics(height)
	private val colors = line.line.colors
	private val text = TextPiece(
		line.line.shortNumber, font, metrics.fontSize, colors.foreground, maxWidth - metrics.textInset, PillMetrics.MINIMUM_TEXT_SCALE,
	)
	private val pictureScale = picture?.let { min(height / it.height, maxWidth / it.width) } ?: 0f

	override val width =
		if (picture != null) picture.width * pictureScale
		else (text.width + metrics.textInset).coerceIn(metrics.minimumWidth, maxWidth)

	override fun draw(canvas: Canvas) {
		if (picture != null) {
			val pictureHeight = picture.height * pictureScale
			val top = (height - pictureHeight) / 2
			canvas.drawBitmap(picture, null, RectF(0f, top, width, top + pictureHeight), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
			return
		}
		val (outline, radius) = metrics.outline to metrics.radius
		canvas.drawRoundRect(0f, 0f, width, height, radius + outline, radius + outline, fill(Hue.WHITE))
		canvas.drawRoundRect(outline, outline, width - outline, height - outline, radius, radius, fill(colors.background))
		canvas.withTranslation((width - text.width) / 2, (height - text.height) / 2) { text.draw(this) }
	}
}

class PlatformPiece(code: String, font: Typeface, size: Float, colors: WidgetColors) : Sketch() {
	private val text = TextPiece(code, font, size, colors.background)
	private val color = colors.platform
	override val width = max(18f, text.width + 10)
	override val height = max(18f, text.height)

	override fun draw(canvas: Canvas) {
		canvas.drawRoundRect(0f, 0f, width, height, 4f, 4f, fill(color))
		canvas.withTranslation((width - text.width) / 2, (height - text.height) / 2) { text.draw(this) }
	}
}

class TimePiece(text: String, font: Typeface, size: Float, color: Int, private val isRealtime: Boolean, isStruck: Boolean) : Sketch() {
	private val label = TextPiece(text, font, size, color, isStruck = isStruck)
	private val waves = stroke(color, 0.95f)
	private val dot = fill(color)
	private val inset = if (isRealtime) WAVES_SIZE + WAVES_GAP else 0f
	override val width = label.width + inset
	override val height = label.height

	override fun draw(canvas: Canvas) {
		if (isRealtime) {
			val x = WAVES_SIZE - DOT_RADIUS
			canvas.drawCircle(x, DOT_HEIGHT, DOT_RADIUS, dot)
			for (radius in WAVES) {
				canvas.drawArc(x - radius, DOT_HEIGHT - radius, x + radius, DOT_HEIGHT + radius, 180f, 90f, false, waves)
			}
		}
		canvas.withTranslation(inset, 0f) { label.draw(this) }
	}

	private companion object {
		const val WAVES_SIZE = 7.2f
		const val WAVES_GAP = 2.7f
		const val DOT_RADIUS = 0.7f
		const val DOT_HEIGHT = 7.35f
		val WAVES = listOf(2.4f, 4.2f, 6.1f)
	}
}

class RefreshPiece(age: String?, font: Typeface, size: Float, private val color: Int, private val showsArrow: Boolean) : Sketch() {
	private val label = age?.let { TextPiece(it, font, size, color) }
	private val inset = label?.let { CLOCK_SIZE + CLOCK_GAP + it.width + AGE_GAP } ?: 0f
	override val width = inset + ARROW_SIZE
	override val height = max(ARROW_SIZE, label?.height ?: 0f)

	override fun draw(canvas: Canvas) {
		if (label != null) {
			val (x, y) = CLOCK_SIZE / 2 to height / 2 + 0.15f
			canvas.drawCircle(x, y, CLOCK_SIZE / 2 - 0.45f, stroke(color, 0.9f))
			canvas.drawPath(
				Path().apply {
					moveTo(x, y - 3.5f)
					lineTo(x, y)
					lineTo(x - 2.8f, y)
				},
				stroke(color, 0.9f),
			)
			canvas.withTranslation(CLOCK_SIZE + CLOCK_GAP, (height - label.height) / 2) { label.draw(this) }
		}
		if (showsArrow) drawArrow(canvas, inset + ARROW_SIZE / 2, height / 2 + 1)
	}

	private fun drawArrow(canvas: Canvas, x: Float, y: Float) {
		val radius = 4.15f
		canvas.drawPath(
			Path().apply {
				arcTo(x - radius, y - radius, x + radius, y + radius, 0f, 270f, true)
				lineTo(x + 2.1f, y - radius)
				moveTo(x - 0.1f, y - radius - 2.2f)
				lineTo(x + 2.1f, y - radius)
				lineTo(x - 0.1f, y - radius + 2.2f)
			},
			stroke(color, 1.4f),
		)
	}

	private companion object {
		const val CLOCK_SIZE = 11f
		const val CLOCK_GAP = 3.8f
		const val AGE_GAP = 8.5f
		const val ARROW_SIZE = 11f
	}
}

class PlacedPiece(val piece: Sketch, val x: Float, val y: Float)

class GroupPiece(override val width: Float, override val height: Float, private val pieces: List<PlacedPiece>) : Sketch() {
	override fun draw(canvas: Canvas) {
		for (placed in pieces) canvas.withTranslation(placed.x, placed.y) { placed.piece.draw(this) }
	}

	companion object {
		fun row(pieces: List<Sketch>, spacing: Float, height: Float): GroupPiece {
			var x = 0f
			val placed = pieces.map { piece -> PlacedPiece(piece, x, (height - piece.height) / 2).also { x += piece.width + spacing } }
			return GroupPiece(max(0f, x - spacing), height, placed)
		}
	}
}

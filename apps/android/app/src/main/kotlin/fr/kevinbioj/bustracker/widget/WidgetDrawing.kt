package fr.kevinbioj.bustracker.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import fr.kevinbioj.bustracker.R
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

class WidgetColors(isDark: Boolean) {
	val label = if (isDark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
	val secondary = if (isDark) 0x99EBEBF5.toInt() else 0x993C3C43.toInt()
	val background = if (isDark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
	val platform = if (isDark) 0xD9FFFFFF.toInt() else 0xD9000000.toInt()
	val onTime = if (isDark) 0xFF22C55E.toInt() else 0xFF15803D.toInt()
	val cancelled = if (isDark) 0xFFEF4444.toInt() else 0xFFB91C1C.toInt()
	val extraCall = if (isDark) 0xFFEAB308.toInt() else 0xFFA16207.toInt()
	val doubtful = if (isDark) 0xFFF97316.toInt() else 0xFFC2410C.toInt()
}

class WidgetFonts(context: Context) {
	val regular: Typeface = context.resources.getFont(R.font.achemine_regular)
	val bold: Typeface = context.resources.getFont(R.font.achemine_bold)
	val code: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
}

abstract class Piece {
	abstract val width: Float
	abstract val height: Float

	abstract fun draw(canvas: Canvas)

	fun render(context: Context): Bitmap {
		val metrics = context.resources.displayMetrics
		val bitmap = createBitmap(
			max(1, ceil(width * metrics.density).toInt()), max(1, ceil(height * metrics.density).toInt()),
		)
		bitmap.density = metrics.densityDpi
		val canvas = Canvas(bitmap)
		canvas.scale(metrics.density, metrics.density)
		draw(canvas)
		return bitmap
	}
}

class TextPiece(
	text: String, font: Typeface, size: Float, color: Int, maxWidth: Float = Float.MAX_VALUE, minimumScale: Float = 1f,
	private val isStruck: Boolean = false,
) : Piece() {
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
			canvas.drawLine(0f, y, width, y, line(paint.color, paint.textSize * STRIKE_THICKNESS))
		}
	}

	private companion object {
		const val TOLERANCE = 0.5f
		const val STRIKE_HEIGHT = 0.27f
		const val STRIKE_THICKNESS = 0.08f
	}
}

class ParagraphPiece(text: String, font: Typeface, size: Float, color: Int, maxWidth: Float) : Piece() {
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

class LinePiece(line: PicturedLine, override val height: Float, maxWidth: Float, font: Typeface) : Piece() {
	private val picture = line.picture
	private val unit = height / 19
	private val outline = unit * 0.5f
	private val colors = line.line.colors
	private val text = TextPiece(
		line.line.shortNumber, font, unit * 13, colors.foreground, maxWidth - 2 * (unit * 3.5f + outline), minimumScale = 0.5f,
	)
	private val pictureScale = picture?.let { min(height / it.height, maxWidth / it.width) } ?: 0f

	override val width =
		if (picture != null) picture.width * pictureScale
		else (text.width + 2 * (unit * 3.5f + outline)).coerceIn(unit * 24 + outline * 2, maxWidth)

	override fun draw(canvas: Canvas) {
		if (picture != null) {
			val pictureHeight = picture.height * pictureScale
			val top = (height - pictureHeight) / 2
			canvas.drawBitmap(picture, null, RectF(0f, top, width, top + pictureHeight), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
			return
		}
		canvas.drawRoundRect(0f, 0f, width, height, unit * 3 + outline, unit * 3 + outline, fill(0xFFFFFFFF.toInt()))
		canvas.drawRoundRect(outline, outline, width - outline, height - outline, unit * 3, unit * 3, fill(colors.background))
		canvas.withTranslation((width - text.width) / 2, (height - text.height) / 2) { text.draw(this) }
	}
}

class PlatformPiece(code: String, font: Typeface, size: Float, colors: WidgetColors) : Piece() {
	private val text = TextPiece(code, font, size, colors.background)
	private val color = colors.platform
	override val width = max(18f, text.width + 10)
	override val height = max(18f, text.height)

	override fun draw(canvas: Canvas) {
		canvas.drawRoundRect(0f, 0f, width, height, 4f, 4f, fill(color))
		canvas.withTranslation((width - text.width) / 2, (height - text.height) / 2) { text.draw(this) }
	}
}

class TimePiece(text: String, font: Typeface, size: Float, color: Int, private val isRealtime: Boolean, isStruck: Boolean) : Piece() {
	private val label = TextPiece(text, font, size, color, isStruck = isStruck)
	private val waves = line(color, 0.95f)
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

class RefreshPiece(age: String?, font: Typeface, size: Float, private val color: Int, private val showsArrow: Boolean = true) : Piece() {
	private val label = age?.let { TextPiece(it, font, size, color) }
	private val inset = label?.let { CLOCK_SIZE + CLOCK_GAP + it.width + AGE_GAP } ?: 0f
	override val width = inset + ARROW_SIZE
	override val height = max(ARROW_SIZE, label?.height ?: 0f)

	override fun draw(canvas: Canvas) {
		if (label != null) {
			val (x, y) = CLOCK_SIZE / 2 to height / 2 + 0.15f
			canvas.drawCircle(x, y, CLOCK_SIZE / 2 - 0.45f, line(color, 0.9f))
			canvas.drawPath(
				Path().apply {
					moveTo(x, y - 3.5f)
					lineTo(x, y)
					lineTo(x - 2.8f, y)
				},
				line(color, 0.9f),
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
			line(color, 1.4f),
		)
	}

	companion object {
		private const val CLOCK_SIZE = 11f
		private const val CLOCK_GAP = 3.8f
		private const val AGE_GAP = 8.5f
		const val ARROW_SIZE = 11f
	}
}

class PlacedPiece(val piece: Piece, val x: Float, val y: Float)

class GroupPiece(override val width: Float, override val height: Float, private val pieces: List<PlacedPiece>) : Piece() {
	override fun draw(canvas: Canvas) {
		for (placed in pieces) canvas.withTranslation(placed.x, placed.y) { placed.piece.draw(this) }
	}

	companion object {
		fun row(pieces: List<Piece>, spacing: Float, height: Float): GroupPiece {
			var x = 0f
			val placed = pieces.map { piece -> PlacedPiece(piece, x, (height - piece.height) / 2).also { x += piece.width + spacing } }
			return GroupPiece(max(0f, x - spacing), height, placed)
		}
	}
}

private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

private fun line(color: Int, width: Float) = fill(color).apply {
	style = Paint.Style.STROKE
	strokeWidth = width
	strokeCap = Paint.Cap.ROUND
	strokeJoin = Paint.Join.ROUND
}

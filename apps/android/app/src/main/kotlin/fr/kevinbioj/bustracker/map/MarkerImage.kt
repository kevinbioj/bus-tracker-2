package fr.kevinbioj.bustracker.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import fr.kevinbioj.bustracker.support.LineColors
import fr.kevinbioj.bustracker.support.Sketch
import fr.kevinbioj.bustracker.support.fill
import kotlin.math.ceil
import kotlin.math.max

/** Ses propriétés suffisent à l'identifier : une sous-classe est une `data class` dont le dessin ne dépend de rien d'autre. */
abstract class MarkerImage : Sketch() {
	val name: String get() = toString()
}

private fun translucent(color: Int, alpha: Float) =
	Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

internal val shadowColor = translucent(Color.BLACK, 0.35f)

private const val MUTED_COLOR = 0xFF6B7280.toInt()

data class TagImage(
	private val text: String,
	private val colors: LineColors,
	private val font: Typeface,
	private val alpha: Float = 0.8f,
	private val size: Float = 11f,
	private val margin: Float = 4f,
	private val minimumWidth: Float = 0f,
	private val isMuted: Boolean = false,
) : MarkerImage() {
	// À la demande : l'animation recrée des centaines d'étiquettes dont le dessin, lui, est déjà fait.
	private val paint by lazy {
		TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
			typeface = font
			textSize = size
			color = colors.foreground
		}
	}
	override val width by lazy { max(minimumWidth, ceil(paint.measureText(text)) + 2 * margin) }
	override val height by lazy { ceil(paint.fontMetrics.descent - paint.fontMetrics.ascent) + 2 }

	override fun draw(canvas: Canvas) {
		if (isMuted) canvas.drawRoundRect(0f, 0f, width, height, 4f, 4f, fill(MUTED_COLOR))
		canvas.drawRoundRect(0f, 0f, width, height, 4f, 4f, fill(translucent(colors.background, if (isMuted) 0.4f else alpha)))
		canvas.drawText(text, (width - paint.measureText(text)) / 2, 1 - paint.fontMetrics.ascent, paint)
	}
}

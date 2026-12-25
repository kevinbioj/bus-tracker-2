package fr.kevinbioj.bustracker.map

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import androidx.core.graphics.createBitmap
import fr.kevinbioj.bustracker.support.Hue
import fr.kevinbioj.bustracker.support.LineColors
import kotlin.math.ceil
import kotlin.math.max

/**
 * Dessin d'un marqueur, mesuré en dp. Ses propriétés suffisent à l'identifier : une sous-classe est une
 * `data class` dont le dessin ne dépend de rien d'autre.
 */
abstract class MarkerImage {
	abstract val width: Float
	abstract val height: Float

	abstract fun draw(canvas: Canvas)

	val name: String get() = toString()

	fun render(): Bitmap {
		val metrics = Resources.getSystem().displayMetrics
		val bitmap = createBitmap(ceil(width * metrics.density).toInt(), ceil(height * metrics.density).toInt())
		bitmap.density = metrics.densityDpi
		val canvas = Canvas(bitmap)
		canvas.scale(metrics.density, metrics.density)
		draw(canvas)
		return bitmap
	}
}

/** Achemine gras. Les marqueurs se dessinent hors de tout contexte : `MapController`, qui en a un, la charge. */
internal lateinit var markerTypeface: Typeface

internal fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

internal fun stroke(color: Int, width: Float) = fill(color).apply {
	style = Paint.Style.STROKE
	strokeWidth = width
	strokeCap = Paint.Cap.ROUND
	strokeJoin = Paint.Join.ROUND
}

private fun translucent(color: Int, alpha: Float) =
	Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

internal val shadowColor = translucent(Color.BLACK, 0.35f)

data class TagImage(
	private val text: String,
	private val colors: LineColors,
	private val alpha: Float = 0.8f,
	private val size: Float = 11f,
	private val margin: Float = 4f,
	private val minimumWidth: Float = 0f,
	/** Grisée, mais sans rien laisser voir de ce qui passe derrière. */
	private val isMuted: Boolean = false,
) : MarkerImage() {
	// À la demande : l'animation recrée des centaines d'étiquettes dont le dessin, lui, est déjà fait.
	private val paint by lazy {
		TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
			typeface = markerTypeface
			textSize = size
			color = colors.foreground
		}
	}
	override val width by lazy { max(minimumWidth, ceil(paint.measureText(text)) + 2 * margin) }
	override val height by lazy { ceil(paint.fontMetrics.descent - paint.fontMetrics.ascent) + 2 }

	override fun draw(canvas: Canvas) {
		if (isMuted) canvas.drawRoundRect(0f, 0f, width, height, 4f, 4f, fill(Hue.GRAY))
		canvas.drawRoundRect(0f, 0f, width, height, 4f, 4f, fill(translucent(colors.background, if (isMuted) 0.4f else alpha)))
		canvas.drawText(text, (width - paint.measureText(text)) / 2, 1 - paint.fontMetrics.ascent, paint)
	}
}

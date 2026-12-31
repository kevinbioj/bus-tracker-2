package fr.kevinbioj.bustracker.support

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.DisplayMetrics
import androidx.core.graphics.createBitmap
import kotlin.math.ceil
import kotlin.math.max

abstract class Sketch {
	abstract val width: Float
	abstract val height: Float

	abstract fun draw(canvas: Canvas)

	fun renderedHeight(metrics: DisplayMetrics): Int = pixels(height, metrics)

	private fun pixels(length: Float, metrics: DisplayMetrics) = max(1, ceil(length * metrics.density).toInt())

	fun render(metrics: DisplayMetrics): Bitmap {
		val bitmap = createBitmap(pixels(width, metrics), pixels(height, metrics))
		bitmap.density = metrics.densityDpi
		val canvas = Canvas(bitmap)
		canvas.scale(metrics.density, metrics.density)
		draw(canvas)
		return bitmap
	}
}

fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

fun stroke(color: Int, width: Float) = fill(color).apply {
	style = Paint.Style.STROKE
	strokeWidth = width
	strokeCap = Paint.Cap.ROUND
	strokeJoin = Paint.Join.ROUND
}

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

	fun render(metrics: DisplayMetrics): Bitmap {
		val bitmap = createBitmap(max(1, ceil(width * metrics.density).toInt()), max(1, ceil(height * metrics.density).toInt()))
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

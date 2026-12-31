package fr.kevinbioj.bustracker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import fr.kevinbioj.bustracker.MainActivity
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.SiteLink
import fr.kevinbioj.bustracker.support.Sketch
import kotlin.math.max

class WidgetViews(private val context: Context) {
	private val fonts = WidgetFonts(context)
	private val density get() = context.resources.displayMetrics.density
	private val isNight: Boolean
		get() = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

	class Actions(val open: PendingIntent, val refresh: PendingIntent)

	private class RefreshButton(val id: Int, val symbol: Int, val progress: Int)

	private val headerButton = RefreshButton(R.id.widget_refresh, R.id.widget_refresh_symbol, R.id.widget_refresh_progress)
	private val messageButton = RefreshButton(R.id.widget_retry, R.id.widget_retry_symbol, R.id.widget_retry_progress)

	private class Images(val themes: List<Boolean>) {
		var bytes = 0L
			private set

		fun count(bitmap: Bitmap) {
			bytes += bitmap.allocationByteCount
		}
	}

	fun build(kind: WidgetKind, content: WidgetContent, moment: WidgetMoment, sizes: List<SizeF>, actions: Actions?): RemoteViews {
		val themes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listOf(false, true) else listOf(isNight)
		val attempts = listOf(sizes to themes, sizes to listOf(isNight), sizes.take(1) to listOf(isNight))
		for ((attemptedSizes, attemptedThemes) in attempts) {
			val images = Images(attemptedThemes)
			val views = attemptedSizes.map { it to build(kind, content, moment, it, images, actions) }
			if (images.bytes <= bitmapBudget || attemptedSizes.size == 1 && attemptedThemes.size == 1) return combine(views)
		}
		error("Aucun rendu")
	}

	private val bitmapBudget: Long
		get() = context.resources.displayMetrics.run { widthPixels.toLong() * heightPixels * 4 }

	private fun combine(views: List<Pair<SizeF, RemoteViews>>): RemoteViews = when {
		views.size == 1 -> views.single().second
		Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> RemoteViews(views.toMap())
		else -> views.sortedBy { (size, _) -> size.width }.let { (portrait, landscape) -> RemoteViews(landscape.second, portrait.second) }
	}

	private fun build(
		kind: WidgetKind, content: WidgetContent, moment: WidgetMoment, size: SizeF, images: Images, actions: Actions?,
	): RemoteViews {
		val scale = context.resources.configuration.fontScale
		val pictures = images.themes.map { WidgetPainter(kind, size, moment, WidgetColors(it), fonts, scale).paint(content) }
		val picture = pictures.first()
		return RemoteViews(context.packageName, R.layout.widget).apply {
			val padding = pixels(picture.padding)
			setViewPadding(R.id.widget_content, padding, padding, padding, padding)
			removeAllViews(R.id.widget_strips)
			val strips = pictures.map { listOfNotNull(it.header) + it.rows }
			val paddings = topPaddings(strips.first())
			for ((index, topPadding) in paddings.withIndex()) addView(R.id.widget_strips, strip(strips.map { it[index] }, topPadding, images))

			show(R.id.widget_message, picture.message != null)
			picture.message?.let { message ->
				setPieces(R.id.widget_message_text, pictures.mapNotNull { it.message?.leading }, images)
				setContentDescription(R.id.widget_message_text, message.description)
			}

			val header = picture.header
			val refresh = picture.refresh
			show(R.id.widget_refresh, header != null && refresh != null)
			show(R.id.widget_retry, header == null && refresh != null)
			if (refresh != null) {
				val button = if (header != null) headerButton else messageButton
				setPieces(button.symbol, pictures.mapNotNull { it.refresh }, images)
				show(button.progress, picture.isRefreshing)
				setContentDescription(button.id, picture.refreshDescription)
				if (header != null) {
					val top = picture.padding + (header.leading.height - refresh.height) / 2
					setViewPadding(
						R.id.widget_refresh, pixels(max(TOUCH_MARGIN, TOUCH_SIZE - picture.padding - refresh.width)), pixels(top),
						padding, pixels(max(0f, TOUCH_SIZE - top - refresh.height)),
					)
				}
			}
			if (actions != null) {
				setOnClickPendingIntent(android.R.id.background, actions.open)
				setOnClickPendingIntent(R.id.widget_refresh, actions.refresh)
				setOnClickPendingIntent(R.id.widget_retry, actions.refresh)
			}
		}
	}

	private fun topPaddings(strips: List<Strip>): List<Int> {
		val metrics = context.resources.displayMetrics
		var bottom = 0f
		var used = 0
		return strips.map { strip ->
			val pieces = listOfNotNull(strip.leading, strip.trailing)
			val top = bottom + strip.topPadding
			val padding = max(0, pixels(top) - used)
			bottom = top + pieces.maxOf { it.height }
			used += padding + pieces.maxOf { it.renderedHeight(metrics) }
			padding
		}
	}

	private fun strip(themes: List<Strip>, topPadding: Int, images: Images) = RemoteViews(context.packageName, R.layout.widget_strip).apply {
		val strip = themes.first()
		setViewPadding(R.id.widget_strip, 0, topPadding, 0, 0)
		setPieces(R.id.widget_strip_leading, themes.map { it.leading }, images)
		setContentDescription(R.id.widget_strip_leading, strip.description)
		show(R.id.widget_strip_trailing, strip.trailing != null)
		if (strip.trailing != null) setPieces(R.id.widget_strip_trailing, themes.mapNotNull { it.trailing }, images)
	}

	private fun RemoteViews.show(id: Int, isVisible: Boolean) = setViewVisibility(id, if (isVisible) View.VISIBLE else View.GONE)

	private fun RemoteViews.setPieces(id: Int, themes: List<Sketch>, images: Images) {
		val bitmaps = themes.map { it.render(context.resources.displayMetrics).also(images::count) }
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && bitmaps.size == 2) {
			setIcon(id, "setImageIcon", Icon.createWithBitmap(bitmaps[0]), Icon.createWithBitmap(bitmaps[1]))
		} else {
			setImageViewBitmap(id, bitmaps[0])
		}
	}

	private fun pixels(length: Float) = (length * density).toInt()

	fun actions(id: Int, configuration: WidgetConfiguration?): Actions {
		val open = if (configuration == null) {
			Intent(context, WidgetConfigurationActivity::class.java)
				.setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
				.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
		} else {
			Intent(Intent.ACTION_VIEW, SiteLink.toStop(configuration.stop), context, MainActivity::class.java)
		}
		return Actions(
			PendingIntent.getActivity(context, id, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS),
			PendingIntent.getBroadcast(context, id, WidgetReceiver.refreshIntent(context, id), FLAGS),
		)
	}

	companion object {
		private const val TOUCH_SIZE = 48f
		private const val TOUCH_MARGIN = 14f
		private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

		val defaultSize = SizeF(338f, 158f)
		val previewSizes = listOf(defaultSize, SizeF(158f, 158f), SizeF(338f, 200f))

		fun sizes(options: Bundle): List<SizeF> {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				@Suppress("DEPRECATION")
				val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
				if (!sizes.isNullOrEmpty()) return sizes.distinct()
			}
			fun length(name: String) = options.getInt(name).toFloat()
			val portrait = SizeF(length(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), length(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
			val landscape = SizeF(length(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), length(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT))
			return listOf(portrait, landscape).filter { it.width > 0 && it.height > 0 }.distinct().ifEmpty { listOf(defaultSize) }
		}
	}
}

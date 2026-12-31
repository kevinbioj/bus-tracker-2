package fr.kevinbioj.bustracker.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.util.SizeF
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.edit
import fr.kevinbioj.bustracker.BuildConfig
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.settings.Settings
import fr.kevinbioj.bustracker.support.interfaceLocale
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ImageStore
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class Widgets(private val context: Context, private val scope: CoroutineScope, private val images: ImageStore) {
	val configurations = WidgetConfigurations(context)
	val views = WidgetViews(context)
	private val cache = ResponseCache(context)
	private val manager = AppWidgetManager.getInstance(context)
	private val alarms = context.getSystemService(AlarmManager::class.java)
	private val power = context.getSystemService(PowerManager::class.java)
	private val mutex = Mutex()

	private val allIds: List<Int>
		get() = WidgetKind.entries.flatMap { manager.getAppWidgetIds(component(it)).asList() }

	private fun component(kind: WidgetKind) = ComponentName(context, providers.getValue(kind))

	fun kind(id: Int): WidgetKind? = manager.getAppWidgetInfo(id)?.provider?.let { provider ->
		WidgetKind.entries.firstOrNull { component(it) == provider }
	}

	fun sizes(id: Int): List<SizeF> = WidgetViews.sizes(manager.getAppWidgetOptions(id))

	fun update(ids: Collection<Int>? = null, isForced: Boolean = false, isTick: Boolean = false): Job = scope.launch {
		mutex.withLock {
			val date = Instant.now().let { if (isTick) roundedTick(it) else it }
			coroutineScope {
				for (id in ids ?: allIds) launch {
					if (!tryUpdate(id, date, isForced) && isForced) WidgetRefreshJob.schedule(context, id)
				}
			}
			schedule(maxOf(date, Instant.now()))
		}
	}

	fun retry(id: Int): Job = scope.launch {
		for (remaining in MAXIMUM_RETRIES - 1 downTo 0) {
			if (mutex.withLock { tryUpdate(id, Instant.now(), isForced = true, isRetried = remaining > 0) }) return@launch
			delay(RETRY_DELAY)
		}
	}

	private suspend fun tryUpdate(id: Int, date: Instant, isForced: Boolean, isRetried: Boolean = false): Boolean =
		try {
			update(id, date, isForced, isRetried)
		} catch (error: CancellationException) {
			throw error
		} catch (error: Exception) {
			Log.w("Widgets", "Widget $id non actualisé", error)
			false
		}

	private suspend fun update(id: Int, date: Instant, isForced: Boolean, isRetried: Boolean): Boolean {
		val kind = kind(id) ?: return true
		val configuration = configurations[id]
		if (configuration == null) {
			show(id, kind, null, WidgetContent.Unconfigured(string(R.string.widget_choose_a_stop)), date)
			return true
		}
		val now = Instant.now()
		val nextRefresh = configurations.nextRefresh(id)
		val isDue = isForced || nextRefresh <= now || nextRefresh > now + Board.QUIET_REFRESH_INTERVAL
		val known = content(kind, configuration, cache.recalled)
		show(id, kind, configuration, known, date, isRefreshing = isDue && (isForced || known is WidgetContent.Unavailable))
		if (!isDue) return true
		val content = withTimeoutOrNull(MAXIMUM_LOADING) { content(kind, configuration, cache.fresh) }
			?: content(kind, configuration, cache.recalled)
		val board = (content as? WidgetContent.Departures)?.board
		configurations.setNextRefresh(id, Board.nextRefresh(board, Instant.now()))
		val isRenewed = content is WidgetContent.Unconfigured ||
			board != null && board.loadedAt != (known as? WidgetContent.Departures)?.board?.loadedAt
		show(id, kind, configuration, content, maxOf(date, Instant.now()), isRefreshing = isRetried && !isRenewed)
		cache.prune()
		return isRenewed
	}

	suspend fun preview(kind: WidgetKind, configuration: WidgetConfiguration): WidgetContent = content(kind, configuration, cache.fresh)

	private suspend fun content(kind: WidgetKind, configuration: WidgetConfiguration, responses: Responses): WidgetContent {
		val loader = BoardLoader(responses, ::picture)
		val served = loader.servedLines(configuration.stop)
		val board = when (kind) {
			WidgetKind.STOP -> loader.load(configuration.stop, configuration.directions, served)
			WidgetKind.LINE -> {
				val line = configuration.line?.takeIf { line -> served.isEmpty() || served.any { it.id == line } }
					?: return WidgetContent.Unconfigured(string(R.string.widget_choose_a_line))
				loader.load(configuration.stop, line, served)
			}
		}
		return if (board == null || board.end <= Instant.now()) WidgetContent.Unavailable else WidgetContent.Departures(board)
	}

	private suspend fun picture(line: Line): Bitmap? = line.cartridgeHref?.let { href ->
		withTimeoutOrNull(MAXIMUM_PICTURE_LOADING) { withContext(Dispatchers.Main) { images.image(href) } }?.asAndroidBitmap()
	}

	fun moment(date: Instant, isRefreshing: Boolean = false) =
		WidgetMoment(date, Settings(context).timeFormat, isFrozen = power.isPowerSaveMode, isRefreshing = isRefreshing)

	private suspend fun show(
		id: Int, kind: WidgetKind, configuration: WidgetConfiguration?, content: WidgetContent, date: Instant,
		isRefreshing: Boolean = false,
	) = withContext(Dispatchers.Default) {
		val actions = views.actions(id, configuration.takeUnless { content is WidgetContent.Unconfigured })
		manager.updateAppWidget(id, views.build(kind, content, moment(date, isRefreshing), sizes(id), actions))
	}

	private fun schedule(displayed: Instant) {
		val tick = WidgetReceiver.tickIntent(context, isWatchdog = false)
		val watchdog = WidgetReceiver.tickIntent(context, isWatchdog = true)
		if (allIds.none { configurations[it] != null }) {
			alarms.cancel(tick)
			alarms.cancel(watchdog)
			return
		}
		val now = Instant.now()
		alarms.set(AlarmManager.RTC, tickTrigger(now, nextMinute(displayed)).toEpochMilli(), tick)
		val delay = if (power.isPowerSaveMode) POWER_SAVE_DELAY else WATCHDOG_DELAY
		alarms.setAndAllowWhileIdle(AlarmManager.RTC, (now + delay).toEpochMilli(), watchdog)
	}

	fun removed(ids: Collection<Int>): Job = scope.launch {
		mutex.withLock {
			configurations.remove(ids)
			schedule(Instant.now())
		}
	}

	fun publishPreviews(): Job? {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
		return scope.launch {
			val preferences = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
			val version = "${BuildConfig.VERSION_CODE}-${interfaceLocale.language}-${context.resources.configuration.fontScale}"
			val category = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
			val published = manager.getInstalledProvidersForPackage(context.packageName, null).filter { it.generatedPreviewCategories and category != 0 }
			if (published.size == WidgetKind.entries.size && preferences.getString(PREVIEW_KEY, null) == version) return@launch
			val now = Instant.now()
			val moment = WidgetMoment(now, Settings(context).timeFormat)
			val isPublished = WidgetKind.entries.all { kind ->
				val content = WidgetContent.Departures(sampleBoard(kind, now))
				val picture = withContext(Dispatchers.Default) { views.build(kind, content, moment, WidgetViews.previewSizes, actions = null) }
				manager.setWidgetPreview(component(kind), category, picture)
			}
			if (isPublished) preferences.edit { putString(PREVIEW_KEY, version) }
		}
	}

	private companion object {
		val providers = mapOf(WidgetKind.STOP to StopDeparturesWidget::class.java, WidgetKind.LINE to LineDeparturesWidget::class.java)
		const val MAXIMUM_RETRIES = 8
		const val RETRY_DELAY = 750L
		const val MAXIMUM_LOADING = 7_000L
		const val MAXIMUM_PICTURE_LOADING = 3_000L
		const val PREVIEW_KEY = "published-previews"
		val WATCHDOG_DELAY: Duration = Duration.ofMinutes(3)
		val POWER_SAVE_DELAY: Duration = Duration.ofMinutes(10)
	}
}

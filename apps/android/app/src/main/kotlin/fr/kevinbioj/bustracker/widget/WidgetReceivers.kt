package fr.kevinbioj.bustracker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import fr.kevinbioj.bustracker.BusTrackerApplication
import kotlinx.coroutines.Job

private val Context.widgets: Widgets get() = (applicationContext as BusTrackerApplication).widgets

private fun BroadcastReceiver.finishAfter(job: Job) {
	val result = goAsync()
	job.invokeOnCompletion { result?.finish() }
}

abstract class DeparturesWidget : AppWidgetProvider() {
	override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = finishAfter(context.widgets.update(ids.asList()))

	override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
		finishAfter(context.widgets.update(listOf(id)))

	override fun onDeleted(context: Context, ids: IntArray) = finishAfter(context.widgets.removed(ids.asList()))

	override fun onRestored(context: Context, oldIds: IntArray, newIds: IntArray) =
		context.widgets.configurations.move(oldIds.zip(newIds))
}

class StopDeparturesWidget : DeparturesWidget()

class LineDeparturesWidget : DeparturesWidget()

class WidgetReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
		finishAfter(
			when (intent.action) {
				ACTION_REFRESH -> context.widgets.update(listOf(id), isForced = true)
				ACTION_TICK -> context.widgets.update(isTick = true)
				else -> context.widgets.update()
			},
		)
	}

	companion object {
		private const val ACTION_REFRESH = "fr.kevinbioj.bustracker.widget.REFRESH"
		private const val ACTION_TICK = "fr.kevinbioj.bustracker.widget.TICK"

		fun refreshIntent(context: Context, id: Int): Intent = Intent(context, WidgetReceiver::class.java)
			.setAction(ACTION_REFRESH)
			.addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
			.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)

		fun tickIntent(context: Context, isWatchdog: Boolean): PendingIntent = PendingIntent.getBroadcast(
			context, if (isWatchdog) 1 else 0, Intent(context, WidgetReceiver::class.java).setAction(ACTION_TICK),
			PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
		)
	}
}

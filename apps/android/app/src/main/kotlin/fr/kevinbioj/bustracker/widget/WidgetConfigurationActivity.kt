package fr.kevinbioj.bustracker.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import fr.kevinbioj.bustracker.app
import fr.kevinbioj.bustracker.support.LocationService
import fr.kevinbioj.bustracker.ui.setAppContent

class WidgetConfigurationActivity : ComponentActivity() {
	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val widgets = app.widgets
		val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
		val kind = widgets.kind(id) ?: return finish()
		setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))

		val known = widgets.configuration(id)
		if (known == null) widgets.update(listOf(id))
		val location = LocationService(this).also { it.attach(this) }
		val setup = WidgetSetup(kind, known, app.settings, app.catalog, location, widgets)
		setAppContent(app.images) {
			WidgetSetupView(setup) { configuration ->
				widgets.configure(id, configuration)
				finish()
			}
		}
	}
}

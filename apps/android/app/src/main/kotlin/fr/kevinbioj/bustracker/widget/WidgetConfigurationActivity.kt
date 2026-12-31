package fr.kevinbioj.bustracker.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import fr.kevinbioj.bustracker.BusTrackerApplication
import fr.kevinbioj.bustracker.settings.Settings
import fr.kevinbioj.bustracker.support.LocationService
import fr.kevinbioj.bustracker.ui.BusTrackerTheme
import fr.kevinbioj.bustracker.ui.LocalImages

class WidgetConfigurationActivity : ComponentActivity() {
	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val app = application as BusTrackerApplication
		val widgets = app.widgets
		val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
		val kind = widgets.kind(id) ?: return finish()
		setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))

		enableEdgeToEdge()
		window.isNavigationBarContrastEnforced = false
		val known = widgets.configurations[id]
		if (known == null) widgets.update(listOf(id))
		val location = LocationService(this).also { it.attach(this) }
		val setup = WidgetSetup(kind, known, Settings(this), location, widgets)
		setContent {
			BusTrackerTheme {
				CompositionLocalProvider(LocalImages provides app.images) {
					WidgetSetupView(setup) { configuration ->
						widgets.configurations[id] = configuration
						widgets.update(listOf(id), isForced = true)
						finish()
					}
				}
			}
		}
	}
}

package fr.kevinbioj.bustracker

import android.app.Application
import android.content.Context
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.catalog.Catalog
import fr.kevinbioj.bustracker.settings.Settings
import fr.kevinbioj.bustracker.support.Strings
import fr.kevinbioj.bustracker.ui.ImageStore
import fr.kevinbioj.bustracker.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class BusTrackerApplication : Application() {
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	val settings by lazy { Settings(this) }
	val catalog by lazy { Catalog(scope) }
	val images by lazy { ImageStore(this, scope) }

	/** Au niveau de l'application : la carte et sa connexion survivent à la recréation de l'activité. */
	val model by lazy { AppModel(this, scope, settings, catalog) }
	val widgets by lazy { Widgets(this, scope, settings, images) }

	override fun onCreate() {
		super.onCreate()
		Strings.load(this)
	}
}

val Context.app: BusTrackerApplication get() = applicationContext as BusTrackerApplication

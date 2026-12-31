package fr.kevinbioj.bustracker

import android.app.Application
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.support.Strings
import fr.kevinbioj.bustracker.ui.ImageStore
import fr.kevinbioj.bustracker.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class BusTrackerApplication : Application() {
	/** Au niveau de l'application : la carte et sa connexion survivent à la recréation de l'activité. */
	val model by lazy { AppModel(this, images) }

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	val images by lazy { ImageStore(this, scope) }
	val widgets by lazy { Widgets(this, scope, images) }

	override fun onCreate() {
		super.onCreate()
		Strings.load(this)
	}
}

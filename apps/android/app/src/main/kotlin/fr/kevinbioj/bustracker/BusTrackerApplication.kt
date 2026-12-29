package fr.kevinbioj.bustracker

import android.app.Application
import fr.kevinbioj.bustracker.app.Analytics
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.support.Strings

class BusTrackerApplication : Application() {
	/** Au niveau de l'application : la carte et sa connexion survivent à la recréation de l'activité. */
	val model by lazy { AppModel(this) }

	override fun onCreate() {
		super.onCreate()
		Strings.load(this)
		Analytics.start(this)
	}
}

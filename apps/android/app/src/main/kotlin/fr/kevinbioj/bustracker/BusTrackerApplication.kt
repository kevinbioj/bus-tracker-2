package fr.kevinbioj.bustracker

import android.app.Application
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.data.Analytics
import fr.kevinbioj.bustracker.map.markerTypeface

class BusTrackerApplication : Application() {
	/** Au niveau de l'application : la carte et sa connexion survivent à la recréation de l'activité. */
	val model by lazy { AppModel(this) }

	override fun onCreate() {
		super.onCreate()
		Analytics.start(this)
		markerTypeface = resources.getFont(R.font.achemine_bold)
	}
}

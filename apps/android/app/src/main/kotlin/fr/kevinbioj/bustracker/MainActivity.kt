package fr.kevinbioj.bustracker

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import fr.kevinbioj.bustracker.app.Analytics
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.app.RootView
import fr.kevinbioj.bustracker.ui.setAppContent

class MainActivity : ComponentActivity() {
	private val model: AppModel get() = app.model

	override fun onCreate(savedInstanceState: Bundle?) {
		Analytics.start(application)
		super.onCreate(savedInstanceState)
		model.location.attach(this)
		lifecycle.addObserver(model.map)
		if (savedInstanceState == null) model.launched(intent.data)
		setAppContent(app.images) { RootView(model) }
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		intent.data?.let(model::open)
	}

	override fun onStart() {
		super.onStart()
		model.realtime.start()
		app.widgets.publishPreviews()
	}

	override fun onStop() {
		model.realtime.stop()
		app.widgets.update()
		super.onStop()
	}
}

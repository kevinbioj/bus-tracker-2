package fr.kevinbioj.bustracker

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.app.RootView
import fr.kevinbioj.bustracker.ui.BusTrackerTheme

class MainActivity : ComponentActivity() {
	private val model: AppModel get() = (application as BusTrackerApplication).model

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		enableEdgeToEdge()
		window.isNavigationBarContrastEnforced = false
		model.location.attach(this)
		lifecycle.addObserver(model.map)
		if (savedInstanceState == null) model.launched(intent.data)
		setContent { BusTrackerTheme { RootView(model) } }
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		intent.data?.let(model::open)
	}

	override fun onStart() {
		super.onStart()
		model.realtime.start()
	}

	override fun onStop() {
		model.realtime.stop()
		super.onStop()
	}
}

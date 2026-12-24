package fr.kevinbioj.bustracker

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.app.RootView
import fr.kevinbioj.bustracker.ui.BusTrackerTheme

class MainActivity : ComponentActivity() {
	private val model: AppModel get() = (application as BusTrackerApplication).model

	private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
		model.location.permissionAnswered()
	}
	private val requestPermission: (Array<String>) -> Unit = { permission.launch(it) }

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		enableEdgeToEdge()
		window.isNavigationBarContrastEnforced = false
		model.location.attach(requestPermission)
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
		// L'accès a pu être accordé depuis les réglages du téléphone.
		model.location.refresh()
		model.realtime.start()
	}

	override fun onStop() {
		model.realtime.stop()
		super.onStop()
	}

	override fun onDestroy() {
		model.location.detach(requestPermission)
		super.onDestroy()
	}
}

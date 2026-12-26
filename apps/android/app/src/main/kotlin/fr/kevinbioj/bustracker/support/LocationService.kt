package fr.kevinbioj.bustracker.support

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

class LocationService(private val context: Context) {
	private val manager = context.getSystemService(LocationManager::class.java)
	private var waiting: CompletableDeferred<Unit>? = null

	var isAuthorized by mutableStateOf(checkPermission())
		private set

	private var permissionRequest: ActivityResultLauncher<Array<String>>? = null

	/** À appeler dès sa création : seule une activité peut afficher la demande du système, et la dernière créée s'en charge. */
	fun attach(activity: ComponentActivity) {
		val request = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
			refresh()
			waiting?.complete(Unit)
			waiting = null
		}
		permissionRequest = request
		activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
			/** L'accès a pu être accordé depuis les réglages du téléphone. */
			override fun onStart(owner: LifecycleOwner) = refresh()

			override fun onDestroy(owner: LifecycleOwner) {
				if (permissionRequest === request) permissionRequest = null
			}
		})
	}

	private fun checkPermission() = PERMISSIONS.any {
		context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
	}

	private fun refresh() {
		isAuthorized = checkPermission()
	}

	/** Demande l'accès s'il manque ; renvoie vrai s'il est accordé. Android ne redemande plus après deux refus. */
	suspend fun authorize(): Boolean {
		refresh()
		val request = permissionRequest
		if (!isAuthorized && request != null) {
			val answer = waiting ?: CompletableDeferred<Unit>().also {
				waiting = it
				request.launch(PERMISSIONS)
			}
			answer.await()
		}
		return isAuthorized
	}

	/** Dernière position connue si elle est récente, relevé immédiat sinon. */
	@SuppressLint("MissingPermission")
	suspend fun coordinate(): Coordinate? {
		if (!isAuthorized) return null
		val last = manager.getProviders(true)
			.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
			.maxByOrNull { it.time }
		val location = last?.takeIf { System.currentTimeMillis() - it.time < 300_000 } ?: current() ?: last
		return location?.let { Coordinate(it.latitude, it.longitude) }
	}

	// Avant Android 12, le système ne liste pas `FUSED_PROVIDER` : le suivant prend le relais.
	@SuppressLint("MissingPermission", "InlinedApi")
	private suspend fun current(): Location? {
		val enabled = manager.getProviders(true)
		val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
			.firstOrNull { it in enabled } ?: return null
		return withTimeoutOrNull(5_000) {
			suspendCancellableCoroutine { continuation ->
				val cancellation = CancellationSignal()
				continuation.invokeOnCancellation { cancellation.cancel() }
				runCatching {
					LocationManagerCompat.getCurrentLocation(manager, provider, cancellation, context.mainExecutor) { continuation.resume(it) }
				}.onFailure { continuation.resume(null) }
			}
		}
	}

	private companion object {
		val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
	}
}

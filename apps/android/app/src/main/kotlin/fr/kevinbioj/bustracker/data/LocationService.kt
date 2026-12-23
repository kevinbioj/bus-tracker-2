package fr.kevinbioj.bustracker.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.kevinbioj.bustracker.support.Coordinate
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

class LocationService(private val context: Context) {
	private val manager = context.getSystemService(LocationManager::class.java)
	private var waiting: CompletableDeferred<Unit>? = null

	var isAuthorized by mutableStateOf(checkPermission())
		private set

	private var requestPermission: ((Array<String>) -> Unit)? = null

	/** Seule une activité peut afficher la demande du système : la dernière créée s'en charge. */
	fun attach(request: (Array<String>) -> Unit) {
		requestPermission = request
	}

	/** Sans effet si une autre activité a déjà pris le relais. */
	fun detach(request: (Array<String>) -> Unit) {
		if (requestPermission === request) requestPermission = null
	}

	private fun checkPermission() = PERMISSIONS.any {
		context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
	}

	fun refresh() {
		isAuthorized = checkPermission()
	}

	fun permissionAnswered() {
		refresh()
		waiting?.complete(Unit)
		waiting = null
	}

	/** Demande l'accès s'il manque ; renvoie vrai s'il est accordé. Android ne redemande plus après deux refus. */
	suspend fun authorize(): Boolean {
		refresh()
		val request = requestPermission
		if (!isAuthorized && request != null) {
			val answer = waiting ?: CompletableDeferred<Unit>().also {
				waiting = it
				request(PERMISSIONS)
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

	@SuppressLint("MissingPermission")
	private suspend fun current(): Location? {
		val enabled = manager.getProviders(true)
		val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
			.firstOrNull { it in enabled } ?: return null
		return withTimeoutOrNull(5_000) {
			suspendCancellableCoroutine { continuation ->
				runCatching {
					manager.getCurrentLocation(provider, null, context.mainExecutor) { continuation.resume(it) }
				}.onFailure { continuation.resume(null) }
			}
		}
	}

	private companion object {
		val PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
	}
}

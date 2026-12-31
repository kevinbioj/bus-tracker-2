package fr.kevinbioj.bustracker.stops

import fr.kevinbioj.bustracker.app.Navigator
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.map.MapCamera
import fr.kevinbioj.bustracker.realtime.LiveData
import fr.kevinbioj.bustracker.support.LocationService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class NearbySearch(
	private val scope: CoroutineScope,
	private val live: LiveData,
	private val navigator: Navigator,
	private val location: LocationService,
	private val camera: MapCamera,
) {
	private var search: Job? = null

	private var isMapAhead = false

	private val isOpen: Boolean get() = navigator.top == Route.Nearby

	val isAroundMap: Boolean get() = isOpen && live.nearby?.isAroundUser == false

	fun start() {
		search?.cancel()
		search = scope.launch {
			val user = if (location.authorize()) location.coordinate() else null
			live.searchNearby(user ?: camera.visibleCenter(), isAroundUser = user != null)
			if (user != null) camera.center(user, MapCamera.PLACE_ZOOM)
		}
	}

	fun stop() {
		search?.cancel()
		live.stopNearby()
	}

	fun mapMoved() {
		isMapAhead = true
		if (isOpen) live.nearby?.let { live.searchNearby(it.center, isAroundUser = false) }
	}

	/** La carte s'est arrêtée : un petit écart ne vaut pas une nouvelle recherche. */
	suspend fun mapSettled() {
		isMapAhead = false
		val origin = live.nearby?.center?.takeIf { isAroundMap } ?: return
		val center = camera.visibleCenter()
		if (origin.metersTo(center) > 50) live.searchNearby(center, isAroundUser = false)
	}

	/** Garde le lieu de la recherche sous le repère quand la feuille change de hauteur, ou qu'on revient d'une course. */
	fun recenter() {
		if (isMapAhead) return
		val origin = live.nearby?.center?.takeIf { isAroundMap } ?: return
		camera.viewport?.let { camera.center(origin, it.zoom) }
	}
}

package fr.kevinbioj.bustracker.stops

import fr.kevinbioj.bustracker.app.Navigator
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.map.LocationService
import fr.kevinbioj.bustracker.map.MapCamera
import fr.kevinbioj.bustracker.realtime.LiveData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Lieu dont on cherche les départs : autour de l'utilisateur, puis au centre de la carte dès qu'on la déplace. */
class NearbySearch(
	private val scope: CoroutineScope,
	private val live: LiveData,
	private val navigator: Navigator,
	private val location: LocationService,
	private val camera: MapCamera,
) {
	private var search: Job? = null

	/** L'utilisateur bouge la carte : le lieu de la recherche n'est plus celui qu'elle montre. */
	private var isMapAhead = false

	private val isOpen: Boolean get() = navigator.sheet.lastOrNull() == Route.Nearby

	/** Les départs se cherchent là où pointe le repère, et non autour de l'utilisateur. */
	val isAroundMap: Boolean get() = isOpen && live.nearby?.isAroundUser == false

	/** Autour de l'utilisateur ou, si sa position est inconnue, du centre de la carte. */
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

	/** Dès que l'utilisateur bouge la carte. La recherche, elle, attend que la carte s'arrête. */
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

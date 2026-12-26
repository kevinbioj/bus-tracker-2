package fr.kevinbioj.bustracker.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.catalog.Catalog
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.filter.MapFilter
import fr.kevinbioj.bustracker.filter.markersEndpoint
import fr.kevinbioj.bustracker.journeys.PositionKind
import fr.kevinbioj.bustracker.journeys.VehicleMarker
import fr.kevinbioj.bustracker.map.LocationService
import fr.kevinbioj.bustracker.map.MapCamera
import fr.kevinbioj.bustracker.map.MapContent
import fr.kevinbioj.bustracker.map.MapController
import fr.kevinbioj.bustracker.realtime.LiveData
import fr.kevinbioj.bustracker.realtime.RealtimeClient
import fr.kevinbioj.bustracker.settings.Announcements
import fr.kevinbioj.bustracker.settings.Settings
import fr.kevinbioj.bustracker.stops.NearbySearch
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.ui.Detent
import fr.kevinbioj.bustracker.ui.ImageStore
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Réunit les morceaux de l'app et les actions qui en touchent plusieurs. Rien n'y est à « rafraîchir » : la carte et
 * les abonnements découlent de l'état, et le suivent d'eux-mêmes.
 */
class AppModel(context: Context) {
	private companion object {
		const val FOLLOW_MIN_ZOOM = 15.0
	}

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	val settings = Settings(context)
	val catalog = Catalog(scope)
	val announcements = Announcements()
	val images = ImageStore(context, scope)
	val location = LocationService(context)
	val navigator = Navigator()
	val live = LiveData()

	/** Thème du téléphone, que seule l'interface connaît. */
	var isSystemDark by mutableStateOf(false)
	var filter by mutableStateOf<MapFilter?>(null)
		private set

	/** Véhicules en circulation sous le filtre, partout et non seulement à l'écran ; nul tant qu'on l'ignore. */
	var filterCount by mutableStateOf<Int?>(null)
		private set

	/** Filtre sur lequel la carte est déjà cadrée : un nouveau compte ne doit pas la déplacer. */
	private var framedFilter: MapFilter? = null

	/** Change pour recadrer la carte sur un filtre déjà posé. */
	private var framingRequest by mutableIntStateOf(0)
	val filteredLines: List<Line> get() = filter?.lineIds.orEmpty().mapNotNull(catalog::line).sortedWith(Line.order)

	val content: MapContent = DisplayedContent(this)
	val map: MapController = MapController(context, scope, content, settings.viewport, ::mapTapped, ::mapMoved)
	val nearby = NearbySearch(scope, live, navigator, location, map.camera)
	val realtime = RealtimeClient(
		scope,
		subscriptions(),
		onOpen = live::connectionOpened,
		onMessage = { message ->
			message.lines.forEach { update -> update.line?.let(catalog::register) }
			live.receive(message)
		},
	)

	val networksInCountries: List<Network> by derivedStateOf { catalog.networks.filter { it.country in settings.countries } }

	val unreadCount: Int get() = announcements.items.count { it.id !in settings.readAnnouncements }

	init {
		scope.launch {
			catalog.ensureLoaded()
			announcements.load()
		}
		observe({ map.camera.viewport?.viewpoint }) { viewpoint -> viewpoint?.let { settings.viewport = it } }
		observe({ map.camera.viewport }) { nearby.mapSettled() }
		observe({ Route.Nearby in navigator.sheet }) { isOpen -> if (isOpen) nearby.start() else nearby.stop() }
		map.camera.onFollowedZoom = { zoom -> navigator.following = navigator.following?.copy(zoom = zoom) }
		observe({ accompanied }) { it?.let(::accompany) }
		observe({ live.neededNetworks(settings.showStopLines) }, catalog::ensureNetworks)
		observe({ Triple(filter, settings.positionKinds, framingRequest) }) { (filter, kinds) ->
			filterCount = null
			if (filter != null) count(filter, kinds) else framedFilter = null
		}
	}

	private fun <T> observe(value: () -> T, action: suspend (T) -> Unit) {
		scope.launch { snapshotFlow(value).collectLatest(action) }
	}

	suspend fun load() {
		catalog.load()
		announcements.load()
	}

	// MARK: Ouverture

	/** L'app s'ouvre, par un lien ou d'elle-même : sans destination, elle se centre sur l'utilisateur. */
	fun launched(link: Uri?) {
		if (link != null) {
			open(link)
		} else if (settings.geolocateOnStart) {
			scope.launch {
				// La demande d'accès n'arrive pas sur un écran vide, ni sur quelqu'un déjà parti ailleurs.
				map.awaitDisplay()
				if (navigator.tab == AppTab.MAP && navigator.sheet.isEmpty() && filter == null) trackUser()
			}
		}
	}

	fun open(link: Uri) {
		when (val destination = SiteLink.parse(link)) {
			is SiteLink.Data -> navigator.open(AppTab.DATA, *listOfNotNull(destination.route).toTypedArray())
			is SiteLink.Map -> {
				showMap()
				destination.viewpoint?.let(map.camera::jumpTo)
				destination.route?.let(::showOnMap)
				scope.launch { filterOf(destination)?.let(::filterBy) }
			}
		}
	}

	private suspend fun filterOf(link: SiteLink.Map): MapFilter? {
		val networkId = link.lineIds.firstOrNull()?.let { catalog.loadLine(it) }?.networkId
		return if (networkId != null) MapFilter(networkId, link.lineIds) else link.networkId?.let { MapFilter(it) }
	}

	// MARK: Carte et feuille

	private fun showMap() {
		navigator.tab = AppTab.MAP
		navigator.isPickingFilter = false
	}

	/** Depuis n'importe quel écran : revient à la carte, y ouvre l'élément et l'y centre. */
	fun showOnMap(route: Route) {
		showMap()
		// Une feuille restée en grand cacherait ce qu'on vient montrer.
		if (navigator.sheetState.detent == Detent.LARGE) navigator.sheetState.detent = Detent.MEDIUM
		openSheet(route)
		aimAt(route)
	}

	/** Revient à la carte, dégagée, et y montre un lieu. */
	fun showOnMap(coordinate: Coordinate) {
		navigator.closeSheet()
		showMap()
		map.camera.center(coordinate, MapCamera.PLACE_ZOOM)
	}

	/**
	 * Revient à la carte, dégagée, et n'y montre que ce qui passe le filtre. Fermer la feuille met fin au suivi d'un
	 * véhicule : la carte se recadre donc même si ce filtre était déjà posé.
	 */
	fun showOnMap(filter: MapFilter) {
		navigator.closeSheet()
		if (filter == this.filter) {
			framedFilter = null
			framingRequest++
		}
		filterBy(filter)
	}

	fun showOnMap(line: Line) {
		MapFilter.of(line)?.let(::showOnMap)
	}

	fun openSheet(route: Route) = navigate(route) { navigator.openSheet(route) }

	/** Empile dans la feuille, en gardant l'écran courant derrière soi. */
	fun push(route: Route) {
		navigate(route) { navigator.pushSheet(route) }
		aimAt(route)
	}

	/** Revient à l'écran précédent de la feuille, et la carte avec lui. Un véhicule suivi la ramène déjà à lui. */
	fun popSheet() {
		navigator.popSheet()
		if (accompanied == null) navigator.sheet.lastOrNull()?.let(::aimAt)
	}

	/** Revenir à un arrêt déjà affiché n'est pas une ouverture. */
	private fun navigate(route: Route, change: () -> Unit) {
		val isAlreadyShown = navigator.sheet.lastOrNull() == route
		change()
		if (route is Route.Stop && !isAlreadyShown) scope.launch { trackStop(route.ref) }
	}

	private fun aimAt(route: Route) {
		val (minZoom, position) = when (route) {
			is Route.Journey -> 14.0 to { journeyPosition(route.id) }
			is Route.Stop -> 16.0 to { live.board(route.ref).value?.coordinate }
			else -> return
		}
		map.camera.aim(minZoom, isWanted = { route in navigator.sheet }, position = position)
	}

	private fun journeyPosition(id: String) = live.journeys[id]?.details?.value?.position?.coordinate

	fun toggleFollow() {
		val id = navigator.activeJourneyId
		if (navigator.isFollowing || id == null) {
			navigator.following = null
		} else {
			navigator.following = Navigator.Following(id, max(map.camera.viewport?.zoom ?: 0.0, FOLLOW_MIN_ZOOM))
			trackFollow(id)
		}
	}

	/** Rien pendant qu'on consulte un arrêt empilé sur la fiche : la carte le montre, et revient au véhicule avec elle. */
	private val accompanied: Navigator.Following?
		get() = navigator.following?.takeIf { navigator.sheet.lastOrNull() == Route.Journey(it.journeyId) }

	private fun accompany(following: Navigator.Following) = map.camera.follow(following.zoom, isWanted = { accompanied == following }) {
		live.journeys[following.journeyId]?.details?.value?.position?.let { it.coordinate to it.bearing }
	}

	/** Répété, il oriente la carte. Les départs à proximité, eux, reviennent autour de l'utilisateur. */
	fun locate() {
		when {
			nearby.isAroundMap -> nearby.start()
			map.camera.target.isUser -> map.camera.cycleTracking()
			else -> scope.launch { trackUser() }
		}
	}

	private suspend fun trackUser() {
		if (location.authorize()) map.camera.trackUser()
	}

	private fun mapMoved() = nearby.mapMoved()

	private fun mapTapped(target: MapController.Target?) {
		when (target) {
			is MapController.Target.Vehicle -> {
				if (navigator.activeJourneyId == target.id && navigator.activeStopRef == null) return
				openSheet(Route.Journey(target.id))
				map.camera.reveal(target.coordinate)
			}
			is MapController.Target.Stop -> {
				openSheet(Route.Stop(target.ref))
				map.camera.reveal(target.coordinate)
			}
			// Toucher la carte rend de la place sans perdre la sélection.
			null -> navigator.sheetState.detent = Detent.COMPACT
		}
	}

	// MARK: Filtre

	/** Change le filtre sans toucher à la feuille, sauf si elle détaillait l'ancien. */
	fun filterBy(filter: MapFilter) = change(filter)

	fun clearFilter() = change(null)

	private fun change(filter: MapFilter?) {
		showMap()
		if (filter == this.filter) return
		if (navigator.sheet.firstOrNull() == Route.LiveLines) navigator.closeSheet()
		this.filter = filter
		if (filter != null) scope.launch { trackFilter(filter) }
	}

	fun filterBy(line: Line) {
		MapFilter.of(line)?.let(::filterBy)
	}

	private suspend fun count(filter: MapFilter, kinds: Set<PositionKind>) {
		if (filter != framedFilter) {
			framedFilter = null
			catalog.loadNetwork(filter.networkId, force = true)
		}
		val markers = API.fetch(markersEndpoint(filter, kinds))?.items ?: return
		filterCount = markers.size
		if (filter != framedFilter && !navigator.isFollowing) frame(filter, markers)
		framedFilter = filter
	}

	private fun frame(filter: MapFilter, markers: List<VehicleMarker>) {
		val coordinates = markers.filter { it.isLocated }.map { it.coordinate }
		if (coordinates.isNotEmpty()) {
			map.camera.fit(coordinates)
		} else {
			catalog.network(filter.networkId)?.viewpoint?.let { map.camera.center(it.center, it.zoom) }
		}
	}
}

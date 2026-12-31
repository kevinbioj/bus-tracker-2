package fr.kevinbioj.bustracker.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.catalog.Catalog
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.filter.MapFilter
import fr.kevinbioj.bustracker.filter.markersEndpoint
import fr.kevinbioj.bustracker.filter.pathBoundsEndpoint
import fr.kevinbioj.bustracker.journeys.PositionKind
import fr.kevinbioj.bustracker.journeys.VehicleMarker
import fr.kevinbioj.bustracker.map.MapCamera
import fr.kevinbioj.bustracker.map.MapContent
import fr.kevinbioj.bustracker.map.MapController
import fr.kevinbioj.bustracker.map.POINTS_MIN_ZOOM
import fr.kevinbioj.bustracker.realtime.LiveData
import fr.kevinbioj.bustracker.realtime.RealtimeClient
import fr.kevinbioj.bustracker.settings.Announcements
import fr.kevinbioj.bustracker.settings.Settings
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Bounds
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.LocationService
import fr.kevinbioj.bustracker.ui.Detent
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class AppModel(context: Context, private val scope: CoroutineScope, val settings: Settings, val catalog: Catalog) {
	private companion object {
		const val FOLLOW_MIN_ZOOM = 15.0

		/** Laisse voir les abords de l'arrêt consulté, juste assez près pour que ses quais restent affichés. */
		const val STOP_MIN_ZOOM = POINTS_MIN_ZOOM + 0.1
	}

	val announcements = Announcements()
	val location = LocationService(context)
	val navigator = Navigator()
	val live = LiveData()

	var isSystemDark by mutableStateOf(false)

	private class Framing(val filter: MapFilter) {
		var isDone = false
	}

	private var framing by mutableStateOf<Framing?>(null)
	val filter: MapFilter? get() = framing?.filter

	var filterCount by mutableStateOf<Int?>(null)
		private set

	val filteredLines: List<Line> get() = filter?.lineIds.orEmpty().mapNotNull(catalog::line).sortedWith(Line.order)

	var isOnboarding by mutableStateOf(false)

	val showsStops: Boolean get() = settings.showStops && !navigator.isFollowing

	val content: MapContent = DisplayedContent(this)
	val map: MapController = MapController(context, scope, content, settings.viewport, ::mapTapped, ::mapMoved, ::followedZoomChanged)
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
		observe({ SheetRoute.Nearby in navigator.sheet }) { isOpen -> if (isOpen) nearby.start() else nearby.stop() }
		observe({ (navigator.top == SheetRoute.Nearby) to navigator.coveredHeight }) { nearby.recenter() }
		observe({ navigator.accompanied }) { it?.let(::accompany) }
		observe({ live.neededNetworks(settings.showStopLines) }, catalog::ensureNetworks)
		observe({ framing to settings.positionKinds }) { (framing, kinds) ->
			filterCount = null
			if (framing != null) count(framing, kinds)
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

	fun launched(link: Uri?) {
		if (link != null) {
			open(link)
		} else if (!settings.hasSeenOnboarding) {
			// La demande d'accès à la position attend la fin de la présentation, qu'elle recouvrirait.
			isOnboarding = true
		} else {
			geolocate()
		}
	}

	private fun geolocate() {
		if (!settings.geolocateOnStart) return
		scope.launch {
			// La demande d'accès n'arrive pas sur un écran vide, ni sur quelqu'un déjà parti ailleurs.
			map.awaitDisplay()
			if (navigator.tab == AppTab.MAP && navigator.sheet.isEmpty() && filter == null) trackUser()
		}
	}

	fun finishOnboarding() {
		val isFirstTime = !settings.hasSeenOnboarding
		settings.hasSeenOnboarding = true
		isOnboarding = false
		if (isFirstTime) geolocate()
	}

	fun open(link: Uri) {
		// Interrompue avant sa fin, la présentation reviendra au prochain lancement.
		isOnboarding = false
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

	fun showOnMap(route: SheetRoute) {
		showMap()
		// Une feuille restée en grand cacherait ce qu'on vient montrer.
		if (navigator.sheetState.detent == Detent.LARGE) navigator.sheetState.detent = Detent.MEDIUM
		openSheet(route)
		aimAt(route)
	}

	fun showOnMap(coordinate: Coordinate) {
		navigator.closeSheet()
		showMap()
		map.camera.center(coordinate, MapCamera.PLACE_ZOOM)
	}

	private fun showOnMap(filter: MapFilter) {
		navigator.closeSheet()
		if (filter != this.filter) return filterBy(filter)
		showMap()
		framing = Framing(filter)
	}

	fun showOnMap(line: Line) {
		MapFilter.of(line)?.let(::showOnMap)
	}

	fun showNetworkOnMap(id: Int) = showOnMap(MapFilter(id))

	fun openSheet(route: SheetRoute) = navigate(route) { navigator.openSheet(route) }

	fun push(route: SheetRoute) {
		navigate(route) { navigator.pushSheet(route) }
		aimAt(route)
	}

	fun popSheet() {
		navigator.popSheet()
		if (navigator.accompanied == null) navigator.top?.let(::aimAt)
	}

	private fun navigate(route: SheetRoute, change: () -> Unit) {
		val isAlreadyShown = navigator.top == route
		change()
		if (route is SheetRoute.Stop && !isAlreadyShown) scope.launch { trackStop(route.ref) }
	}

	private fun aimAt(route: SheetRoute) {
		val (minZoom, position) = when (route) {
			is SheetRoute.Journey -> 14.0 to { journeyPosition(route.id) }
			is SheetRoute.Stop -> STOP_MIN_ZOOM to { live.board(route.ref).value?.coordinate }
			SheetRoute.Nearby, SheetRoute.LiveLines, is SheetRoute.ScheduledJourney -> return
		}
		map.camera.aim(minZoom, isWanted = { route in navigator.sheet }, position = position)
	}

	private fun journeyPosition(id: String) = live.journey(id)?.position?.coordinate

	fun toggleFollow() {
		val id = navigator.activeJourneyId
		if (navigator.isFollowing || id == null) {
			navigator.following = null
		} else {
			navigator.following = Navigator.Following(id, max(map.camera.viewport?.zoom ?: 0.0, FOLLOW_MIN_ZOOM))
			trackFollow(id)
		}
	}

	private fun accompany(following: Navigator.Following) = map.camera.follow(following.zoom, isWanted = { navigator.accompanied == following }) {
		live.journey(following.journeyId)?.position?.let { it.coordinate to it.bearing }
	}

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

	private fun followedZoomChanged(zoom: Double) {
		navigator.following = navigator.following?.copy(zoom = zoom)
	}

	private fun mapTapped(target: MapController.Target?) {
		when (target) {
			is MapController.Target.Vehicle -> {
				if (navigator.activeJourneyId == target.id && navigator.activeStopRef == null) return
				openSheet(SheetRoute.Journey(target.id))
				map.camera.reveal(target.coordinate)
			}
			is MapController.Target.Stop -> {
				openSheet(SheetRoute.Stop(target.ref))
				map.camera.reveal(target.coordinate)
			}
			is MapController.Target.Call -> {
				val route = SheetRoute.Stop(target.stopRef)
				navigate(route) { navigator.consult(route) }
				map.camera.reveal(target.coordinate)
			}
			// Toucher la carte rend de la place sans perdre la sélection.
			null -> navigator.sheetState.detent = Detent.COMPACT
		}
	}

	// MARK: Filtre

	fun filterBy(filter: MapFilter?) {
		showMap()
		if (filter == this.filter) return
		if (navigator.sheet.firstOrNull() == SheetRoute.LiveLines) navigator.closeSheet()
		framing = filter?.let(::Framing)
		if (filter != null) scope.launch { trackFilter(filter) }
	}

	fun filterBy(line: Line) {
		MapFilter.of(line)?.let(::filterBy)
	}

	private suspend fun count(framing: Framing, kinds: Set<PositionKind>): Unit = coroutineScope {
		val filter = framing.filter
		val pathBounds = if (framing.isDone) null else async { API.fetch(pathBoundsEndpoint(filter)) }
		if (!framing.isDone) catalog.loadNetwork(filter.networkId, force = true)
		val markers = API.fetch(markersEndpoint(filter, kinds))?.items ?: return@coroutineScope
		filterCount = markers.size
		val area = pathBounds?.await()
		if (!framing.isDone && !navigator.isFollowing) frame(filter, area, markers)
		framing.isDone = true
	}

	private fun frame(filter: MapFilter, pathBounds: Bounds?, markers: List<VehicleMarker>) {
		val coordinates = pathBounds?.corners.orEmpty() + markers.filter { it.isLocated }.map { it.coordinate }
		if (coordinates.isNotEmpty()) {
			map.camera.fit(coordinates)
		} else {
			catalog.network(filter.networkId)?.viewpoint?.let { map.camera.center(it.center, it.zoom) }
		}
	}
}

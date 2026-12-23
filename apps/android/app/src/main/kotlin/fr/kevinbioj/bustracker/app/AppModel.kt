package fr.kevinbioj.bustracker.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.data.API
import fr.kevinbioj.bustracker.data.Analytics
import fr.kevinbioj.bustracker.data.Catalog
import fr.kevinbioj.bustracker.data.ImageStore
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.LocationService
import fr.kevinbioj.bustracker.data.MarkersResponse
import fr.kevinbioj.bustracker.data.Network
import fr.kevinbioj.bustracker.data.RealtimeClient
import fr.kevinbioj.bustracker.data.Settings
import fr.kevinbioj.bustracker.data.Subscription
import fr.kevinbioj.bustracker.data.Viewpoint
import fr.kevinbioj.bustracker.map.MapCamera
import fr.kevinbioj.bustracker.map.MapController
import fr.kevinbioj.bustracker.map.POINTS_MIN_ZOOM
import fr.kevinbioj.bustracker.map.STOPS_MIN_ZOOM
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.ui.Detent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Réunit les morceaux de l'app et les actions qui en touchent plusieurs. Rien n'y est à « rafraîchir » : la carte et
 * les abonnements découlent de l'état, et le suivent d'eux-mêmes.
 */
class AppModel(context: Context) {
	val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	val settings = Settings(context)
	val catalog = Catalog(scope)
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
	val filteredLines: List<Line> get() = filter?.lines(catalog).orEmpty()

	val content = DisplayedContent(settings, catalog, location, live, navigator, ::filter, ::isSystemDark)
	val map = MapController(context, scope, content, settings.viewport, ::mapTapped, ::searchNearbyAroundMap)
	val realtime = RealtimeClient(
		scope,
		listOf(
			Subscription(::markersMessage),
			Subscription(::stopsMessage) { seq, message -> if (!ClientMessages.hasStops(message)) live.stops.clear(seq) },
			Subscription({ ClientMessages.journey(navigator.activeJourneyId) }),
			Subscription({ ClientMessages.stop(navigator.activeStopRef?.let(live::boardKey)) }),
			Subscription({ ClientMessages.nearby(live.nearby?.center) }),
		),
		onOpen = live::connectionOpened,
		onMessage = { message ->
			message.lines?.forEach { update -> update.line?.let(catalog::register) }
			live.receive(message)
		},
	)

	val displayedNetworks: List<Network> by derivedStateOf {
		networksInCountries.filter { it.hasVehiclesFeature || !settings.onlyNetworksWithHistory }
	}
	val networksInCountries: List<Network> by derivedStateOf { catalog.networks.filter { it.country in settings.countries } }

	val unreadCount: Int get() = catalog.announcements.count { it.id !in settings.readAnnouncements }

	init {
		scope.launch { catalog.load() }
		observe({ map.camera.viewport?.viewpoint }) { viewpoint -> viewpoint?.let { settings.viewport = it } }
		observe({ map.camera.viewport }) { moveNearbyToMapCenter() }
		observe({ live.neededNetworks(settings.showStopLines) }, catalog::ensureNetworks)
		observe({ filter }) { filter ->
			filterCount = null
			if (filter != null) frame(filter)
		}
	}

	/** Exécute [action] à chaque changement de [value], en abandonnant la précédente si elle n'a pas fini. */
	private fun <T> observe(value: () -> T, action: suspend (T) -> Unit) {
		scope.launch { snapshotFlow(value).collectLatest(action) }
	}

	// MARK: Abonnements

	private fun markersMessage() = map.camera.viewport?.let {
		ClientMessages.markers(it.bounds, filter, settings.countries, settings.positionKinds, navigator.activeJourneyId)
	}

	private fun stopsMessage() = map.camera.viewport?.let {
		val showsStops = settings.showStops && it.zoom >= STOPS_MIN_ZOOM
		// Les quais se chargent un peu avant le zoom qui les montre.
		val withPoints = filter?.isByLine == true || it.zoom >= POINTS_MIN_ZOOM - 0.5
		ClientMessages.stops(it.bounds.takeIf { showsStops }, filter, withPoints)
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
				if (navigator.tab == AppTab.MAP && navigator.sheet.isEmpty() && filter == null) locate()
			}
		}
	}

	suspend fun locate() {
		if (location.authorize()) map.camera.trackUser()
	}

	fun open(link: Uri) {
		// `bustracker://data/lines/8` ou `bustracker://bus-tracker.fr/data/lines/8`.
		val segments = listOfNotNull(link.host?.takeIf { it.isNotEmpty() }) + link.pathSegments
		val data = segments.indexOf("data").takeIf { it in 0..1 }
		if (data != null) {
			val id = segments.getOrNull(data + 2)?.toIntOrNull()
			val route = if (id == null) null else when (segments[data + 1]) {
				"networks" -> Route.Network(id)
				"lines" -> Route.Line(id)
				"vehicles" -> Route.Vehicle(id)
				else -> null
			}
			navigator.open(AppTab.DATA, *listOfNotNull(route).toTypedArray())
			return
		}

		navigator.tab = AppTab.MAP
		link.fragment?.split(",")?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 3 }?.let { (longitude, latitude, zoom) ->
			map.camera.jumpTo(Viewpoint(Coordinate(latitude, longitude), zoom))
		}
		link.getQueryParameter("marker-id")?.let { showOnMap(Route.Journey(it)) }
		link.getQueryParameter("stop")?.let { showOnMap(Route.Stop(it)) }
		if (link.getQueryParameter("nearby") != null) showOnMap(Route.Nearby)
		link.getQueryParameter("network-id")?.toIntOrNull()?.let { apply(MapFilter(it)) }
		val lineIds = link.getQueryParameter("line-id")?.split(",")?.mapNotNull { it.toIntOrNull() }.orEmpty().take(MapFilter.MAXIMUM_LINES)
		if (lineIds.isNotEmpty()) scope.launch { catalog.loadLine(lineIds.first())?.networkId?.let { apply(MapFilter(it, lineIds)) } }
	}

	// MARK: Carte et feuille

	/** Depuis n'importe quel écran : revient à la carte, y ouvre l'élément et l'y centre. */
	fun showOnMap(route: Route) {
		navigator.tab = AppTab.MAP
		navigator.isPickingFilter = false
		// Une feuille restée en grand cacherait ce qu'on vient montrer.
		if (navigator.sheetState.detent == Detent.LARGE) navigator.sheetState.detent = Detent.MEDIUM
		trackStop(route)
		navigator.openSheet(route)
		aimAt(route)
	}

	/** Revient à la carte, dégagée, et y montre un lieu. */
	fun showOnMap(coordinate: Coordinate) {
		navigator.closeSheet()
		navigator.tab = AppTab.MAP
		map.camera.center(coordinate, 15.5)
	}

	/** Revient à la carte, dégagée, et n'y montre que ce qui passe le filtre. */
	fun showOnMap(filter: MapFilter) {
		navigator.closeSheet()
		apply(filter)
	}

	/** Empile dans la feuille, en gardant l'écran courant derrière soi. */
	fun push(route: Route) {
		val isOnMap = route is Route.Journey || route is Route.Stop
		trackStop(route)
		// Ce qui se voit sur la carte lui laisse la moitié de l'écran ; le reste se lit en grand.
		navigator.pushSheet(route, if (isOnMap) Detent.MEDIUM else Detent.LARGE)
		aimAt(route)
	}

	/** Centre la carte sur un élément de la feuille dès que sa position est connue. */
	private fun aimAt(route: Route) {
		val (minZoom, position) = when (route) {
			is Route.Journey -> 14.0 to { journeyPosition(route.id) }
			is Route.Stop -> 16.0 to { live.board(route.ref).board?.coordinate }
			else -> return
		}
		map.camera.aim(minZoom, isWanted = { route in navigator.sheet }, position = position)
	}

	private fun journeyPosition(id: String) = live.journeys[id]?.details?.coordinate

	val isFollowing: Boolean get() = map.camera.target == MapCamera.Target.VEHICLE

	fun toggleFollow() {
		val id = navigator.activeJourneyId
		if (isFollowing || id == null) {
			map.camera.stopFollowing()
		} else {
			map.camera.aim(15.0, follows = true, isWanted = { navigator.activeJourneyId == id }) { journeyPosition(id) }
			trackFollow(id)
		}
	}

	private fun mapTapped(target: MapController.Target?) {
		when (target) {
			is MapController.Target.Vehicle -> {
				if (navigator.activeJourneyId == target.id && navigator.activeStopRef == null) return
				navigator.openSheet(Route.Journey(target.id))
				map.camera.reveal(target.coordinate)
			}
			is MapController.Target.Stop -> {
				trackStop(Route.Stop(target.ref))
				navigator.openSheet(Route.Stop(target.ref), Detent.MEDIUM)
				map.camera.reveal(target.coordinate)
			}
			// Toucher la carte rend de la place sans perdre la sélection.
			null -> navigator.sheetState.detent = Detent.COMPACT
		}
	}

	// MARK: Départs à proximité

	private var nearbySearch: Job? = null

	/** L'utilisateur bouge la carte : le lieu de la recherche n'est plus celui qu'elle montre. */
	private var isMapAhead = false

	/** Ils se cherchent là où pointe le repère, et non autour de l'utilisateur. */
	val isNearbyAroundMap: Boolean get() = navigator.sheet.lastOrNull() == Route.Nearby && live.nearby?.isAroundUser == false

	/** Autour de l'utilisateur ou, si sa position est inconnue, du centre de la carte. */
	fun searchNearby() {
		nearbySearch?.cancel()
		nearbySearch = scope.launch {
			val user = if (location.authorize()) location.coordinate() else null
			live.searchNearby(user ?: map.camera.visibleCenter(), isAroundUser = user != null)
			if (user != null) map.camera.center(user, 15.5)
		}
	}

	fun stopNearby() {
		nearbySearch?.cancel()
		live.stopNearby()
	}

	/** Dès que l'utilisateur bouge la carte. La recherche, elle, attend que la carte s'arrête. */
	private fun searchNearbyAroundMap() {
		isMapAhead = true
		if (navigator.sheet.lastOrNull() != Route.Nearby) return
		live.nearby?.let { live.searchNearby(it.center, isAroundUser = false) }
	}

	/** La carte s'est arrêtée : un petit écart ne vaut pas une nouvelle recherche. */
	private suspend fun moveNearbyToMapCenter() {
		isMapAhead = false
		val origin = live.nearby?.center?.takeIf { isNearbyAroundMap } ?: return
		val center = map.camera.visibleCenter()
		if (origin.metersTo(center) > 50) live.searchNearby(center, isAroundUser = false)
	}

	/** Garde le lieu de la recherche sous le repère quand la feuille change de hauteur, ou qu'on revient d'une course. */
	fun recenterNearby() {
		if (isMapAhead) return
		val origin = live.nearby?.center?.takeIf { isNearbyAroundMap } ?: return
		map.camera.viewport?.let { map.camera.center(origin, it.zoom) }
	}

	// MARK: Filtre

	/** Change le filtre sans toucher à la feuille, sauf si elle détaillait l'ancien. */
	fun apply(filter: MapFilter?) {
		navigator.isPickingFilter = false
		navigator.tab = AppTab.MAP
		if (filter != this.filter && navigator.sheet.firstOrNull() == Route.LiveLines) navigator.closeSheet()
		if (filter != null && filter != this.filter) trackFilter(filter)
		this.filter = filter
	}

	private suspend fun frame(filter: MapFilter) {
		catalog.loadNetwork(filter.networkId, force = true)
		val everywhere = listOf("swLat" to "-90", "swLon" to "-180", "neLat" to "90", "neLon" to "180")
		val response = API.tryGet<MarkersResponse>("vehicle-journeys", "markers", query = everywhere + filter.query + positionQuery(settings.positionKinds)) ?: return
		filterCount = response.items.size
		val coordinates = response.items.map { Coordinate(it.position.latitude, it.position.longitude) }
			.filter { it.latitude != 0.0 && it.longitude != 0.0 }
		val center = catalog.network(filter.networkId)?.embedMapCenter
		if (coordinates.isNotEmpty()) {
			map.camera.fit(coordinates)
		} else if (center?.size == 3) {
			map.camera.center(Coordinate(center[1], center[0]), center[2])
		}
	}

	// MARK: Mesure d'usage

	private fun trackFilter(filter: MapFilter) {
		scope.launch {
			// Les numéros des lignes arrivent avec leur réseau.
			catalog.loadNetwork(filter.networkId)
			Analytics.capture(
				"map_filtered",
				"filter_type" to if (filter.isByLine) "line" else "network",
				"network_id" to filter.networkId,
				"network_name" to catalog.network(filter.networkId)?.name,
				"line_ids" to filter.lineIds.takeIf { filter.isByLine },
				"line_numbers" to filter.lines(catalog).map { it.number }.takeIf { filter.isByLine },
			)
		}
	}

	/** À appeler avant d'ouvrir l'écran : revenir à un arrêt déjà affiché n'est pas une ouverture. */
	private fun trackStop(route: Route) {
		if (route !is Route.Stop || navigator.sheet.lastOrNull() == route) return
		// `Main` et non le `Main.immediate` de [scope] : l'attente commence une fois l'écran ouvert.
		scope.launch(Dispatchers.Main) {
			// Le nom de l'arrêt arrive avec son tableau, sauf si l'utilisateur est reparti avant.
			val (board) = snapshotFlow { live.describedBy(route.ref) to (navigator.activeStopRef == route.ref) }
				.first { (board, isOpen) -> board != null || !isOpen }
			Analytics.capture(
				"stop_departures_opened",
				"stop_ref" to route.ref,
				"stop_name" to (board?.stopPoint?.name ?: board?.stop?.name),
				"platform_code" to board?.stopPoint?.platformCode,
				"network_ids" to board?.stop?.networkIds,
			)
		}
	}

	private fun trackFollow(journeyId: String) {
		val journey = live.journeys[journeyId]?.details
		Analytics.capture(
			"vehicle_followed",
			"journey_id" to journeyId,
			"vehicle_id" to journey?.vehicle?.id,
			"vehicle_number" to journey?.vehicle?.number,
			"network_id" to journey?.networkId,
			"network_name" to catalog.network(journey?.networkId)?.name,
			"line_id" to journey?.lineId,
			"line_number" to catalog.line(journey?.lineId)?.number,
		)
	}
}

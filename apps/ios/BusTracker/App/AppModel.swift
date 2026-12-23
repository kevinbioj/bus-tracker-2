import MapKit
import SwiftUI

/// Feuille affichée par-dessus la carte. Il n'y a de place que pour une seule à la fois.
enum MapModal: Identifiable {
	case details, filter, displayOptions

	var id: Self { self }
}

/// État de l'app et navigation. Ce que le serveur doit envoyer et ce que la carte doit montrer s'en
/// déduisent, dans `MapContent.swift`.
@Observable
final class AppModel {
	let settings = Settings()
	let catalog = Catalog()
	let announcements = Announcements()
	let live = LiveData()
	let realtime = RealtimeClient()
	let location = LocationService()
	let map = MapController()

	var tab = AppTab.map
	var dataPath: [Route] = []
	var searchPath: [Route] = []
	var sheet = DetailSheet()
	/// Outil ouvert à la place de la fiche, qui revient quand il se ferme.
	private var tool: MapModal?

	private(set) var filter: MapFilter?
	private(set) var filterCount: Int?
	private var arrivalStops: Set<String> = []
	/// L'utilisateur bouge la carte : le lieu des départs à proximité n'est plus celui qu'elle montre.
	@ObservationIgnored private var isMapAhead = false

	init() {
		realtime.onOpen = { [weak self] in
			self?.map.vehicles.expectEverything()
			self?.live.forgetStops()
		}
		realtime.onUpdate = { [weak self] in self?.receive($0) }
		map.onTap = { [weak self] in self?.mapTapped($0) }
		map.onUserPan = { [weak self] in
			self?.sheet.following = nil
			self?.searchNearbyAroundMap()
		}
		map.coveredHeight = { [weak self] in
			guard let self else { return 0 }
			return self.sheet.covered(of: self.map.height)
		}
		keepMapInSync()
	}

	private func receive(_ update: ServerMessage.Update) {
		if let markers = update.markers { map.vehicles.apply(markers) }
		catalog.register(update.lines.compactMap(\.line))
		live.apply(update)
	}

	// MARK: Ouverture

	/// Un lien donne déjà une destination à l'app, qui n'a alors ni question à poser ni à se recentrer.
	func start(openedByLink: Bool) async {
		map.restoreViewport()
		async let catalog: Void = catalog.load()
		async let announcements: Void = announcements.load()
		if settings.geolocateOnStart, !openedByLink { await locate() }
		_ = await (catalog, announcements)
	}

	func locate() async {
		if await location.authorize() { map.trackUser() }
	}

	func open(_ url: URL) {
		switch SiteLink(url) {
		case .data(let route):
			tab = .data
			if let route { dataPath = [route] }
		case .map(let viewport, let route, let filter):
			tab = .map
			if let viewport { map.center(on: viewport, animated: false) }
			if let route { showOnMap(route) }
			switch filter {
			case .network(let id): setFilter(.init(networkId: id))
			case .lines(let ids):
				Task {
					guard let networkId = await API.fetch(.line(ids[0]))?.networkId else { return }
					setFilter(.init(networkId: networkId, lineIds: ids))
				}
			case nil: break
			}
		case nil: break
		}
	}

	// MARK: Feuilles

	var modal: MapModal? {
		get {
			guard tab == .map else { return nil }
			return tool ?? (sheet.root == nil ? nil : .details)
		}
		set {
			// SwiftUI n'écrit ici que pour fermer la feuille affichée.
			guard newValue == nil, let modal else { return }
			if modal == .details { closeSheet() } else { tool = nil }
		}
	}

	func pickFilter() { tool = .filter }
	func chooseDisplayOptions() { tool = .displayOptions }

	func openSheet(_ route: Route) {
		trackStop(opening: route)
		sheet.open(route)
	}

	func closeSheet() { sheet = .init() }

	func showOnMap(_ route: Route) {
		tab = .map
		tool = nil
		openSheet(route)
		sheet.awaitingCenter = route
	}

	func push(_ route: Route) {
		trackStop(opening: route)
		sheet.push(route)
		sheet.awaitingCenter = route
	}

	func toggleFollow() {
		sheet.following = sheet.isFollowing ? nil : sheet.journeyId.map { .init(journeyId: $0, zoom: max(map.zoom, 15)) }
		if sheet.isFollowing { trackFollow() }
	}

	private func mapTapped(_ target: MapController.Target?) {
		switch target {
		case .vehicle(let id):
			guard sheet.journeyId != id || sheet.stopRef != nil else { return }
			openSheet(.journey(id))
			if let coordinate = map.vehicles.coordinate(of: id) { map.reveal(coordinate) }
		case .stop(let stop):
			openSheet(.stop(stop.ref))
			map.reveal(stop.coordinate)
		case nil: sheet.detent = DetailSheet.compact
		}
	}

	// MARK: Filtre

	func setFilter(_ filter: MapFilter?) {
		tab = .map
		tool = nil
		guard self.filter != filter else { return }
		self.filter = filter
		filterCount = nil
		// La liste de ce qui circule portait sur l'ancien filtre ; la carte montre le nouveau.
		if sheet.root == .liveLines { closeSheet() }
		guard let filter else { return }
		Task {
			await catalog.loadNetwork(filter.networkId, force: true)
			trackFilter(filter)
			await fit(filter)
		}
	}

	func setFilter(_ line: Line) {
		if let networkId = line.networkId { setFilter(.init(networkId: networkId, lineIds: [line.id])) }
	}

	func showAlone(networkId: Int) {
		closeSheet()
		setFilter(.init(networkId: networkId))
	}

	func showAlone(_ line: Line) {
		closeSheet()
		setFilter(line)
	}

	var filteredNetwork: Network? { catalog.network(filter?.networkId) }
	var filteredLines: [Line] { filter?.lineIds.compactMap(catalog.line) ?? [] }

	private func fit(_ filter: MapFilter) async {
		guard let markers = await API.fetch(.markers(filter))?.items, self.filter == filter else { return }
		filterCount = markers.count
		let coordinates = markers.filter(\.isLocated).map(\.coordinate)
		if !coordinates.isEmpty {
			map.fit(coordinates)
		} else if let viewport = catalog.network(filter.networkId)?.defaultViewport {
			map.center(on: viewport)
		}
	}

	func showPlace(_ coordinate: CLLocationCoordinate2D) {
		closeSheet()
		tab = .map
		map.center(on: .place(at: coordinate))
	}

	// MARK: Réseaux

	var displayedNetworks: [Network] { catalog.networks.filter { settings.countries.contains($0.country) } }
	func isFavorite(_ network: Network) -> Bool { settings.favoriteNetworks.contains(network.id) }
	func toggleFavorite(_ network: Network) { settings.favoriteNetworks.formSymmetricDifference([network.id]) }

	// MARK: Arrêts

	func boardKey(for ref: String) -> BoardKey {
		.init(ref: ref, direction: arrivalStops.contains(ref) ? .arrivals : .departures)
	}

	func setDirection(_ direction: BoardDirection, for ref: String) {
		if direction == .arrivals { arrivalStops.insert(ref) } else { arrivalStops.remove(ref) }
	}

	/// Autour de l'utilisateur ou, si sa position est inconnue, du centre de la carte.
	func searchNearby() async {
		if await location.authorize(), let coordinate = location.coordinate {
			sheet.nearbyOrigin = .user(coordinate)
			map.center(on: .place(at: coordinate))
		} else {
			sheet.nearbyOrigin = .map(map.visibleCenter)
		}
	}

	/// Dès que l'utilisateur bouge la carte. La recherche, elle, attend que la carte s'arrête.
	private func searchNearbyAroundMap() {
		isMapAhead = true
		if sheet.top == .nearby, case .user(let coordinate) = sheet.nearbyOrigin { sheet.nearbyOrigin = .map(coordinate) }
	}

	/// La carte s'est arrêtée : un petit écart ne vaut pas une nouvelle recherche.
	func moveNearbyToMapCenter() {
		isMapAhead = false
		guard sheet.isNearbyAroundMap, let origin = sheet.nearbyOrigin?.coordinate else { return }
		let center = map.visibleCenter
		if MKMapPoint(origin).distance(to: MKMapPoint(center)) > 50 { sheet.nearbyOrigin = .map(center) }
	}

	/// Garde le lieu de la recherche sous le repère quand la feuille change de hauteur, ou qu'on revient d'une course.
	func recenterNearby() {
		guard !isMapAhead, sheet.isNearbyAroundMap, let origin = sheet.nearbyOrigin?.coordinate else { return }
		map.center(on: .init(center: origin, zoom: map.zoom))
	}
}

import MapKit
import SwiftUI

enum MapTool { case filter, displayOptions }

enum MapModal: Hashable, Identifiable {
	case onboarding, details, tool(MapTool)

	var id: Self { self }
}

@Observable
final class AppModel {
	let settings = Settings()
	let catalog = Catalog()
	let announcements = Announcements()
	let live = LiveData()
	let realtime = RealtimeClient()
	let location = LocationService()
	let map = MapController()
	@ObservationIgnored let followActivity = FollowActivity()

	var tab = AppTab.map
	var dataPath: [DataRoute] = []
	var sheet = DetailSheet()
	var isDocked = false
	var windowHeight: CGFloat = 0
	/// Ce qu'une barre verticale réserve à droite de la feuille, sur l'iPhone Duo fermé.
	var sheetTrailingInset: CGFloat = 0
	var tool: MapTool?
	var isOnboarding = false

	private(set) var filter: MapFilter?
	private(set) var filterCount: Int?
	var boardDirections: [String: BoardDirection] = [:]
	var schedules: [JourneyDate: JourneyCalls] = [:]
	var scheduledGirouettes: [ScheduledJourney: Remote<Girouette>] = [:]

	init() {
		realtime.onUpdate = { [unowned self] in receive($0) }
		map.onTap = { [unowned self] in mapTapped($0) }
		map.onUserPan = { [unowned self] in attachNearbyToMap() }
		map.onFollowedZoom = { [unowned self] in sheet.following?.zoom = $0 }
		map.onSettle = { [unowned self] in moveNearbyToMapCenter() }
		map.coveredInsets = { [unowned self] in covered(of: $0) }
		map.onResize = { [unowned self] in keepSheetSubjectVisible() }
		resumeFollow()
		keepMapInSync()
		keepSchedulesInSync()
		keepActivityInSync()
		keepWidgetsInSync()
	}

	func keep<Value: Equatable & Sendable>(_ value: KeyPath<AppModel, Value>, _ apply: @escaping (AppModel, Value) -> Void) {
		Task {
			var last: Value?
			for await current in Observations({ self[keyPath: value] }) where current != last {
				last = current
				apply(self, current)
			}
		}
	}

	private func receive(_ update: ServerMessage.Update) {
		if let markers = update.markers { map.vehicles.apply(markers) }
		catalog.register(update.lines.compactMap(\.line))
		live.apply(update)
	}

	// MARK: Ouverture

	func start(openedByLink: Bool) async {
		map.restoreViewport()
		async let references: Void = loadReferences()
		if !openedByLink {
			// La demande d'accès à la position attend la fin de la présentation, qu'elle recouvrirait.
			if !settings.hasSeenOnboarding { isOnboarding = true } else if settings.geolocateOnStart, !sheet.isFollowing { await locate() }
		}
		await references
	}

	func finishOnboarding() {
		let isFirstTime = !settings.hasSeenOnboarding
		settings.hasSeenOnboarding = true
		isOnboarding = false
		if isFirstTime, settings.geolocateOnStart { Task { await locate() } }
	}

	private func loadReferences() async {
		async let news: Void = announcements.ensureLoaded()
		await catalog.ensureLoaded()
		await news
	}

	func locate() async {
		if sheet.isNearbyAroundMap {
			await searchNearby()
		} else if await location.authorize() {
			map.cycleTracking()
		}
	}

	func open(_ url: URL) {
		// Interrompue avant sa fin, la présentation reviendra au prochain lancement.
		isOnboarding = false
		switch SiteLink(url) {
		case .data(let route): showData(route)
		case .map(let viewport, let route, let filter):
			showMap()
			if let viewport { map.center(on: viewport, animated: false) }
			if let route, !sheet.returnToFollowed(route) { showOnMap(route) }
			switch filter {
			case .network(let id): setFilter(.init(networkId: id))
			case .lines(let ids):
				Task {
					guard let networkId = await catalog.loadLine(ids[0])?.networkId else { return }
					setFilter(.init(networkId: networkId, lineIds: ids))
				}
			case nil: break
			}
		case nil: break
		}
	}

	func showData(_ route: DataRoute?) {
		tab = .data
		if let route { dataPath = [route] }
	}

	// MARK: Feuilles

	var modal: MapModal? {
		get {
			if isOnboarding { return .onboarding }
			guard tab == .map else { return nil }
			return tool.map(MapModal.tool) ?? (isDetailSheetOpen ? .details : nil)
		}
		set {
			// SwiftUI n'écrit ici que pour fermer la feuille affichée.
			guard newValue == nil, let modal else { return }
			switch modal {
			case .onboarding: finishOnboarding()
			case .details: sheet.close()
			case .tool: tool = nil
			}
		}
	}

	var isDetailSheetOpen: Bool { sheet.root != nil && !isDocked }

	var hasDockedSheet: Bool { isDocked && sheet.root != nil }
	var showsDockedFilter: Bool { isDocked && filter != nil }
	var dockedCover: CGFloat { hasDockedSheet ? DetailSheet.dockedWidth + 2 * DetailSheet.dockedMargin : 0 }

	func covered(of mapSize: CGSize) -> UIEdgeInsets {
		.init(top: 0, left: dockedCover, bottom: isDetailSheetOpen ? sheet.height(in: mapSize) : 0, right: 0)
	}

	private func showMap() {
		tab = .map
		tool = nil
	}

	func openSheet(_ route: SheetRoute) { navigate(to: route) { $0.open(route) } }

	func push(_ route: SheetRoute) { navigate(to: route) { $0.push(route) } }

	private func navigate(to route: SheetRoute, _ change: (inout DetailSheet) -> Void) {
		let isAlreadyShown = sheet.top == route
		change(&sheet)
		if !isAlreadyShown, case .stop(let ref) = route { trackStop(ref) }
	}

	func showOnMap(_ route: SheetRoute) {
		showMap()
		openSheet(route)
		sheet.awaitingCenter = route
	}

	func toggleFollow() {
		sheet.following = sheet.isFollowing ? nil : sheet.journeyId.map { .init(journeyId: $0, zoom: max(map.zoom, DetailSheet.Following.minimumZoom)) }
		if sheet.isFollowing { trackFollow() }
	}

	private func resumeFollow() {
		guard let id = followActivity.journeyId else { return }
		sheet.open(.journey(id))
		sheet.following = .init(journeyId: id, zoom: DetailSheet.Following.minimumZoom)
	}

	private func mapTapped(_ target: MapController.Target?) {
		switch target {
		case .vehicle(let vehicle):
			guard sheet.journeyId != vehicle.id || sheet.stopRef != nil else { return }
			openSheet(.journey(vehicle.id))
			map.reveal(vehicle.coordinate)
		case .stop(let ref, let coordinate):
			openSheet(.stop(ref))
			map.reveal(coordinate)
		case .call(let stopRef, let coordinate):
			let route = SheetRoute.stop(stopRef)
			navigate(to: route) { $0.consult(route) }
			map.reveal(coordinate)
		case nil: sheet.detent = DetailSheet.compact
		}
	}

	// MARK: Filtre

	func setFilter(_ filter: MapFilter?) {
		showMap()
		guard self.filter != filter else { return }
		self.filter = filter
		filterCount = nil
		if sheet.root == .liveLines { sheet.close() }
		guard let filter else { return }
		Task {
			await catalog.loadNetwork(filter.networkId, force: true)
			trackFilter(filter)
			await fit(filter)
		}
	}

	func setFilter(_ line: Line) {
		if let filter = MapFilter(line) { setFilter(filter) }
	}

	func showAlone(networkId: Int) { showAlone(.init(networkId: networkId)) }

	func showAlone(_ line: Line) {
		if let filter = MapFilter(line) { showAlone(filter) }
	}

	private func showAlone(_ filter: MapFilter) {
		sheet.close()
		guard self.filter == filter else { return setFilter(filter) }
		showMap()
		Task { await fit(filter) }
	}

	var filteredNetwork: Network? { catalog.network(filter?.networkId) }
	var filteredLines: [Line] { (filter?.lineIds?.compactMap(catalog.line) ?? []).inNetworkOrder() }

	func recount() async {
		guard let filter else { return }
		filterCount = nil
		_ = await count(filter)
	}

	private func count(_ filter: MapFilter) async -> [VehicleMarker]? {
		let kinds = settings.positionKinds
		guard let markers = await API.fetch(.markers(filter, kinds: kinds))?.items, self.filter == filter else { return nil }
		if kinds == settings.positionKinds { filterCount = markers.count }
		return markers
	}

	private func fit(_ filter: MapFilter) async {
		async let pathBounds = API.fetch(.pathBounds(filter))
		guard let markers = await count(filter) else { return }
		let coordinates = (await pathBounds?.corners ?? []) + markers.filter(\.isLocated).map(\.coordinate)
		guard self.filter == filter, !sheet.isFollowing else { return }
		if !coordinates.isEmpty {
			map.fit(coordinates)
		} else if let viewport = catalog.network(filter.networkId)?.embedMapCenter.flatMap(Viewport.init(longitudeLatitudeZoom:)) {
			map.center(on: viewport)
		}
	}

	func showPlace(_ coordinate: CLLocationCoordinate2D) {
		sheet.close()
		showMap()
		map.center(on: .place(at: coordinate))
	}

	// MARK: Réseaux

	var displayedNetworks: [Network] { catalog.networks.filter { settings.countries.contains($0.country) } }
}

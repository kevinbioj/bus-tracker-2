import MapKit

extension AppModel {
	private static let stopsMinimumZoom = 14.0
	/// Un cran plus tôt que sur le web : un écran de téléphone montre moins de terrain au même zoom.
	private static let stopPointsMinimumZoom = 15.5
	private static let stopPointsLoadingZoom = 15.0
	private static let maximumBadges = 5

	func keepMapInSync() {
		keep(\.subscriptions) { model, subscriptions in
			model.live.expectNearby(at: subscriptions.nearby?.coordinate)
			model.realtime.subscriptions = subscriptions
		}
		keep(\.location.isAuthorized) { if $1 { $0.map.showUser() } }
		keep(\.shownNetworkIds) { $0.catalog.ensureNetworks($1) }
		keep(\.settings.positionKinds) { model, _ in Task { await model.recount() } }
		keep(\.mapStyle) { $0.map.apply($1) }
		keep(\.vehicleStyle) { $0.map.vehicles.style = $1 }
		keep(\.stopMarks) { $0.map.stops.show($1) }
		keep(\.activeJourney?.path) { $0.map.vehicles.path = $1 }
		keep(\.journeyTrace) { $0.map.journeyPath.show($1, isGliding: $0.map.vehicles.isGliding) }
		keep(\.callMarks) { $0.map.calls.show($1) }
		keep(\.lineTraces) { $0.map.linePaths.show($1) }
		keep(\.awaitedViewport) { model, viewport in
			guard let viewport else { return }
			model.map.center(on: .init(center: viewport.center, zoom: max(model.map.zoom, viewport.zoom)))
			model.sheet.awaitingCenter = nil
		}
		keep(\.sheet.isFollowing) { $0.map.isReservedToJourney = $1 }
		keep(\.followedVehicle) { model, vehicle in
			guard let vehicle else { return model.map.stopFollowing() }
			model.map.follow(vehicle.position.coordinate, zoom: vehicle.zoom, heading: vehicle.position.bearing)
		}
	}

	private func keep<Value: Equatable & Sendable>(
		_ value: KeyPath<AppModel, Value>, _ apply: @escaping (AppModel, Value) -> Void
	) {
		Task {
			var last: Value?
			for await current in Observations({ self[keyPath: value] }) where current != last {
				last = current
				apply(self, current)
			}
		}
	}

	// MARK: Serveur

	private func showsStops(at zoom: Double) -> Bool { settings.showStops && zoom >= Self.stopsMinimumZoom }

	/// Filtrée par ligne, la carte a la place de montrer les quais à tout zoom.
	private func showsStopPoints(at zoom: Double, from minimum: Double) -> Bool { filter?.selectsLines == true || zoom >= minimum }

	private var subscriptions: Subscriptions {
		var subscriptions = Subscriptions(journeyId: sheet.journeyId, stop: sheet.stopRef.map(boardKey))
		if sheet.root == .nearby, let origin = sheet.nearbyOrigin?.coordinate {
			subscriptions.nearby = .init(latitude: origin.latitude, longitude: origin.longitude)
		}
		guard let area = map.visibleArea else { return subscriptions }
		let networkIds = filter.map { [$0.networkId] }
		let lineIds = filter?.selectedLineIds
		// Un peu plus large que l'écran, pour que les éléments soient déjà là quand la carte glisse.
		let margin = 0.1
		subscriptions.markers = .init(
			bounds: area.bounds.widened(by: margin), networkIds: networkIds, lineIds: lineIds,
			positionTypes: settings.positionKinds, countryCodes: filter == nil ? settings.countries : nil, includeMarker: sheet.journeyId)
		if !sheet.isFollowing, showsStops(at: area.zoom) {
			let withStopPoints = showsStopPoints(at: area.zoom, from: Self.stopPointsLoadingZoom)
			subscriptions.stops = .init(
				// Une station se cherche par son barycentre : il peut sortir de l'écran quand ses quais y sont encore.
				bounds: area.bounds.widened(by: margin, meters: withStopPoints ? 500 : 0),
				networkIds: networkIds, lineIds: lineIds, withStopPoints: withStopPoints)
		}
		return subscriptions
	}

	private var shownNetworkIds: Set<Int> {
		var ids = Set([activeJourney?.details.value?.networkId].compactMap { $0 })
		if settings.showStopLines {
			for stop in live.stops.items.values { for point in stop.stopPoints { ids.formUnion(point.lines.map(\.networkId)) } }
		}
		if let board = activeBoard { ids.formUnion(board.stop.networkIds + board.departures.compactMap(\.lineNetworkId)) }
		ids.formUnion((live.nearby.value ?? []).compactMap(\.lineNetworkId))
		return ids
	}

	// MARK: Carte

	private var activeJourney: LiveData.JourneyState? { sheet.journeyId.flatMap { live.journeys[$0] } }
	private var activeBoard: StopBoard? { sheet.stopRef.flatMap(board) }

	private var mapStyle: MapStyle { .init(theme: settings.mapTheme, background: settings.mapBackground) }

	private var vehicleStyle: VehicleLayer.Style {
		var style = VehicleLayer.Style(selectedId: sheet.journeyId, showsNumbers: settings.showVehicleNumber)
		if filter?.selectsLines == true { style.labelMinimumZoom = 0 }
		style.showsOnlySelected = sheet.isFollowing
		return style
	}

	private var stopMarks: [StopMark] {
		let zoom = map.visibleArea?.zoom ?? 0
		let board = activeBoard
		var marks: [StopMark] = []
		// En suivi, les seuls arrêts montrés sont ceux de la course, et celui qu'on y consulte.
		if !sheet.isFollowing, showsStops(at: zoom) {
			let showsPoints = showsStopPoints(at: zoom, from: Self.stopPointsMinimumZoom)
			let showsBadges = settings.showStopLines && zoom >= Self.stopPointsMinimumZoom
			let selectedArea = board?.stop.ref ?? sheet.stopRef
			let selectedPoint = board?.stopPoint?.ref
			for stop in live.stops.items.values {
				if !showsPoints || stop.stopPoints.isEmpty {
					marks.append(.init(
						ref: stop.ref, coordinate: stop.coordinate, name: stop.name, mode: stop.mode, isSelected: selectedArea == stop.ref))
				}
				for point in stop.stopPoints where showsPoints {
					let name = point.name ?? stop.name
					marks.append(.init(
						ref: point.ref, coordinate: point.coordinate, name: point.platformCode.map { "\(name) (\($0))" } ?? name,
						mode: point.mode ?? stop.mode, badges: showsBadges ? badges(for: point) : [],
						isSelected: [selectedPoint, sheet.stopRef].contains(point.ref) || (selectedPoint == nil && selectedArea == stop.ref)))
				}
			}
		}
		// L'arrêt consulté reste repérable à tout zoom.
		if let board, !marks.contains(where: \.isSelected) {
			marks.append(.init(
				ref: board.stopPoint?.ref ?? board.stop.ref, coordinate: board.coordinate, name: board.name, mode: board.stop.mode,
				isSelected: true))
		}
		return marks
	}

	private func badges(for point: StopPoint) -> [StopMark.Badge] {
		let lines = point.lines.compactMap { catalog.line($0.id) }.filter(\.isActive).inNetworkOrder()
		var badges = lines.prefix(Self.maximumBadges).map { StopMark.Badge(text: $0.number, colors: $0.colors) }
		if lines.count > Self.maximumBadges { badges.append(.others(lines.count - Self.maximumBadges)) }
		return badges
	}

	/// Attendre les couleurs de la ligne évite un tracé noir, puis de la bonne couleur.
	private var tracedJourney: (journey: Journey, colors: LineColors)? {
		guard settings.pathDisplay != .disabled, let journey = activeJourney?.details.value else { return nil }
		guard let lineId = journey.lineId else { return (journey, .init()) }
		return catalog.line(lineId).map { (journey, $0.colors) }
	}

	private var journeyTrace: JourneyTrace? {
		guard let (journey, colors) = tracedJourney, let path = activeJourney?.path, path.coordinates.count > 1 else { return nil }
		return .init(path: path, colors: colors, progress: path.progress(of: journey.position))
	}

	private var callMarks: [CallMark] {
		guard settings.showJourneyStops, let (journey, colors) = tracedJourney else { return [] }
		return journey.calls.compactMap { call in
			call.coordinate.map {
				.init(order: call.stopOrder, name: call.stopName, coordinate: $0, colors: colors, kind: call.kind(isAdded: journey.isAdded))
			}
		}
	}

	private var lineTraces: [LineTrace] {
		guard settings.pathDisplay == .journeysAndLines, !sheet.isFollowing, activeJourney?.path == nil else { return [] }
		return filteredLines.compactMap { line in live.linePaths[line.id].map { .init(colors: line.colors, segments: $0) } }
	}

	// MARK: Caméra

	private var awaitedViewport: Viewport? {
		// Refermé avant d'avoir répondu, un arrêt n'a plus à attirer la carte.
		guard sheet.awaitingCenter == sheet.top else { return nil }
		return switch sheet.awaitingCenter {
		case .journey(let id):
			live.journeys[id]?.details.value.map { .init(center: $0.position.coordinate, zoom: 14) }
		case .stop(let ref):
			board(ref).map { .init(center: $0.coordinate, zoom: 16) }
		default: nil
		}
	}

	private nonisolated struct FollowedVehicle: Equatable, Sendable {
		let position: Journey.Position
		let zoom: Double
		/// La feuille, en changeant de taille, déplace le milieu de ce qui reste visible.
		let isSheetCompact: Bool
	}

	/// Rien pendant qu'on consulte un arrêt empilé sur la fiche : la carte le montre, et revient au véhicule avec elle.
	private var followedVehicle: FollowedVehicle? {
		guard sheet.isFollowing, let following = sheet.following, sheet.top == .journey(following.journeyId),
			let position = activeJourney?.details.value?.position
		else { return nil }
		return .init(position: position, zoom: following.zoom, isSheetCompact: sheet.isCompact)
	}
}

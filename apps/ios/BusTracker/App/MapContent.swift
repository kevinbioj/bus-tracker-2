import MapKit

/// Tout ce que la carte montre et tout ce que le serveur envoie se déduit de l'état de l'app. Ces valeurs
/// sont recalculées dès que l'une des données qu'elles lisent change ; rien n'est à prévenir à la main.
extension AppModel {
	private static let stopsMinimumZoom = 14.0
	/// Un cran plus tôt que sur le web : un écran de téléphone montre moins de terrain au même zoom.
	private static let stopPointsMinimumZoom = 15.5
	/// Les quais sont demandés un peu avant de s'afficher.
	private static let stopPointsLoadingZoom = 15.0
	private static let maximumBadges = 5

	func keepMapInSync() {
		keep(\.subscriptions) { model, subscriptions in
			// Se désabonner des arrêts fait oublier au serveur ceux qu'il a envoyés.
			if subscriptions.stops == nil { model.live.forgetStops() }
			if subscriptions.nearby == nil { model.live.forgetNearby() }
			model.realtime.subscriptions = subscriptions
		}
		keep(\.location.isAuthorized) { if $1 { $0.map.showUser() } }
		keep(\.shownNetworkIds) { $0.catalog.ensureNetworks($1) }
		keep(\.map.visibleArea) { model, _ in model.moveNearbyToMapCenter() }
		keep(\.mapStyle) { $0.map.apply($1) }
		keep(\.vehicleStyle) { $0.map.vehicles.style = $1 }
		keep(\.stopMarks) { $0.map.stops.show($1) }
		keep(\.journeyTrace) { $0.map.paths.show($1) }
		keep(\.callMarks) { $0.map.paths.show($1) }
		keep(\.lineTraces) { $0.map.paths.show($1) }
		keep(\.awaitedViewport) { model, viewport in
			guard let viewport else { return }
			model.map.center(on: .init(center: viewport.center, zoom: max(model.map.zoom, viewport.zoom)))
			model.sheet.awaitingCenter = nil
		}
		// Recentrée à chaque relevé, même immobile : l'utilisateur a pu consulter un arrêt entre-temps.
		keep(\.followedJourney) { model, journey in
			guard let journey, let zoom = model.sheet.following?.zoom else { return }
			model.map.center(on: .init(center: journey.position.coordinate, zoom: zoom))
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

	private var subscriptions: Subscriptions {
		var subscriptions = Subscriptions(journeyId: sheet.journeyId, stop: sheet.stopRef.map(boardKey))
		if sheet.root == .nearby, let origin = sheet.nearbyOrigin?.coordinate {
			subscriptions.nearby = .init(latitude: origin.latitude, longitude: origin.longitude)
		}
		guard let area = map.visibleArea else { return subscriptions }
		let networkIds = filter.map { [$0.networkId] }
		let lineIds = filter.flatMap { $0.selectsLines ? $0.lineIds : nil }
		// Un peu plus large que l'écran, pour que les éléments soient déjà là quand la carte glisse.
		let margin = 0.1
		subscriptions.markers = .init(
			bounds: area.bounds.widened(by: margin), networkIds: networkIds, lineIds: lineIds,
			positionTypes: settings.positionKinds.count < PositionKind.allCases.count
				? PositionKind.allCases.filter(settings.positionKinds.contains) : nil,
			countryCodes: filter == nil ? settings.countries.sorted() : nil, includeMarker: sheet.journeyId)
		if settings.showStops, area.zoom >= Self.stopsMinimumZoom {
			let withStopPoints = lineIds != nil || area.zoom >= Self.stopPointsLoadingZoom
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
	private var activeBoard: StopBoard? { sheet.stopRef.flatMap { live.knownBoard(boardKey(for: $0)) } }

	private var mapStyle: MapController.Style { .init(theme: settings.mapTheme, background: settings.mapBackground) }

	private var vehicleStyle: VehicleLayer.Style {
		var style = VehicleLayer.Style(selectedId: sheet.journeyId, showsNumbers: settings.showVehicleNumber)
		if filter?.selectsLines == true { style.labelMinimumZoom = 0 }
		return style
	}

	private var stopMarks: [StopMark] {
		let zoom = map.visibleArea?.zoom ?? 0
		let board = activeBoard
		var marks: [StopMark] = []
		if settings.showStops, zoom >= Self.stopsMinimumZoom {
			let showsPoints = filter?.selectsLines == true || zoom >= Self.stopPointsMinimumZoom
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
		if lines.count > Self.maximumBadges {
			badges.append(.init(text: "+\(lines.count - Self.maximumBadges)", colors: .init(fill: "E5E5E5", text: "262626")))
		}
		return badges
	}

	/// Course à tracer et couleurs de sa ligne. Attendre celles-ci évite un tracé noir, puis de la bonne couleur.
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
				.init(order: call.stopOrder, name: call.stopName, coordinate: $0, colors: colors, kind: journey.kind(of: call))
			}
		}
	}

	private var lineTraces: [LineTrace] {
		guard settings.pathDisplay == .journeysAndLines, activeJourney?.path == nil else { return [] }
		return filteredLines.compactMap { line in live.linePaths[line.id].map { .init(colors: line.colors, segments: $0) } }
	}

	// MARK: Caméra

	/// Élément à centrer, au zoom qu'il faut au moins pour le voir.
	private var awaitedViewport: Viewport? {
		switch sheet.awaitingCenter {
		case .journey(let id):
			live.journeys[id]?.details.value.map { .init(center: $0.position.coordinate, zoom: 14) }
		case .stop(let ref):
			live.boards[boardKey(for: ref)]?.value.map { .init(center: $0.coordinate, zoom: 16) }
		default: nil
		}
	}

	private var followedJourney: Journey? { sheet.isFollowing ? activeJourney?.details.value : nil }
}

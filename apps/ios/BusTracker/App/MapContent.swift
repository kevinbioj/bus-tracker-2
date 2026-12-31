import MapKit

extension AppModel {
	private static let stopsMinimumZoom = 13.5
	/// Plus tôt que sur le web : un écran de téléphone montre moins de terrain au même zoom.
	private static let stopPointsMinimumZoom = 15.0
	private static let stopPointsLoadingZoom = 14.5
	private static let consultedStopZoom = stopPointsMinimumZoom + 0.1
	private static let maximumBadges = 5
	/// Plus loin, le serveur ne regarderait qu'une partie des stations de l'écran, et leurs points se toucheraient.
	private static let lineStopsMinimumZoom = 9.0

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
		keep(\.journeyTrace) { $0.map.show($1) }
		keep(\.callMarks) { $0.map.calls.show($1) }
		keep(\.lineTraces) { $0.map.linePaths.show($1) }
		keep(\.lineStops) { $0.map.linePaths.show($1) }
		keep(\.awaitedViewport) { model, viewport in
			guard let viewport else { return }
			model.map.center(on: .init(center: viewport.center, zoom: max(model.map.zoom, viewport.zoom)))
			model.sheet.awaitingCenter = nil
		}
		keep(\.dockedMargins) { $0.map.ownMargins = $1 }
		keep(\.sheet.isFollowing) { $0.map.isReservedToJourney = $1 }
		keep(\.followedVehicle) { model, vehicle in
			if let vehicle { model.follow(vehicle) } else { model.map.stopFollowing() }
		}
		keep(\.sheetPlacement) { model, _ in model.recenterSheetSubject() }
	}

	func keepActivityInSync() {
		keep(\.widgetSettings) { model, settings in
			settings.save()
			model.followActivity.refresh()
		}
		keep(\.followedDate) { model, date in
			if let date { Task { await model.loadSchedule(of: date) } }
		}
		keep(\.followedJourney) { model, journey in
			model.followActivity.show(journey)
			if journey == .gone { model.closeSheet() }
		}
	}

	private var followedDetails: Journey? { sheet.isFollowing ? activeJourney?.details.value : nil }
	private var followedDate: JourneyDate? { followedDetails?.date }

	private func loadSchedule(of date: JourneyDate) async {
		await retry(every: 30) {
			guard followedDate == date, followedSchedule?.date != date, let stopRef = followedDetails?.calls.first?.stopRef else { return true }
			guard let found = await API.fetch(date.scheduledCalls(from: stopRef)) else { return nil }
			if followedDate == date { followedSchedule = .init(date: date, calls: found.calls) }
			return true
		}
	}

	private var followedJourney: FollowedJourney {
		guard sheet.isFollowing, let id = sheet.journeyId else { return .none }
		switch live.journeys[id]?.details {
		case .loaded(let journey):
			let line = catalog.line(journey.lineId)
			if journey.lineId != nil, line == nil { return .pending }
			let scheduled = followedSchedule.flatMap { $0.date == journey.date ? $0.calls : nil } ?? []
			let state = FollowAttributes.ContentState(journey, line: line, scheduled: scheduled, previous: followActivity.state(of: id))
			return .running(id: id, state: state, seenAt: journey.position.recordedAt.date)
		case .unavailable: return .gone
		case .loading, nil: return .pending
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

	private func showsStops(at zoom: Double) -> Bool { !sheet.isFollowing && settings.showStops && zoom >= Self.stopsMinimumZoom }

	private func showsLineStops(at zoom: Double) -> Bool {
		settings.showStops && zoom >= Self.lineStopsMinimumZoom && !tracedLines.isEmpty
	}

	private func showsStopPoints(at zoom: Double, from minimum: Double) -> Bool { filter?.selectsLines == true || zoom >= minimum }

	private var subscriptions: Subscriptions {
		var subscriptions = Subscriptions(journeyId: sheet.journeyId, stop: sheet.stopRef.map(boardKey))
		if sheet.root == .nearby, let origin = sheet.nearbyOrigin?.coordinate {
			subscriptions.nearby = .init(latitude: origin.latitude, longitude: origin.longitude)
		}
		guard let area = map.visibleArea else { return subscriptions }
		let networkIds = filter.map { [$0.networkId] }
		let lineIds = filter?.selectedLineIds
		let margin = 0.1
		subscriptions.markers = .init(
			bounds: area.bounds.widened(by: margin), networkIds: networkIds, lineIds: lineIds,
			positionTypes: settings.positionKinds, countryCodes: filter == nil ? settings.countries : nil, includeMarker: sheet.journeyId)
		// Une station se cherche par son barycentre : il peut sortir de l'écran quand ses quais y sont encore.
		let wideBounds = area.bounds.widened(by: margin, meters: 500)
		if showsStops(at: area.zoom) {
			let withStopPoints = showsStopPoints(at: area.zoom, from: Self.stopPointsLoadingZoom) || tracedJourney != nil
			subscriptions.stops = .init(
				bounds: withStopPoints ? wideBounds : area.bounds.widened(by: margin),
				networkIds: networkIds, lineIds: lineIds, withStopPoints: withStopPoints)
		} else if showsLineStops(at: area.zoom) {
			subscriptions.stops = .init(bounds: wideBounds, networkIds: networkIds, lineIds: lineIds, withStopPoints: true)
		}
		return subscriptions
	}

	/// Sans les lignes de ces réseaux, `DepartureRows` masquerait leurs départs.
	private var shownNetworkIds: Set<Int> {
		var ids = Set([activeJourney?.details.value?.networkId].compactMap { $0 })
		if settings.showStopLines {
			for stop in live.stops.items.values { for point in stop.stopPoints { ids.formUnion(point.lines.map(\.networkId)) } }
		}
		if let board = consultedStop?.board { ids.formUnion(board.stop.networkIds + board.departures.compactMap(\.lineNetworkId)) }
		ids.formUnion((live.nearby.value ?? []).compactMap(\.lineNetworkId))
		return ids
	}

	// MARK: Carte

	private var activeJourney: LiveData.JourneyState? { sheet.journeyId.flatMap { live.journeys[$0] } }

	private var mapStyle: MapStyle { .init(theme: settings.mapTheme, background: settings.mapBackground) }

	private var vehicleStyle: VehicleLayer.Style {
		var style = VehicleLayer.Style(selectedId: sheet.journeyId, showsNumbers: settings.showVehicleNumber)
		if filter?.selectsLines == true { style.labelMinimumZoom = 0 }
		style.showsOnlySelected = sheet.isFollowing
		return style
	}

	private var stopMarks: [StopMark] {
		let zoom = map.visibleArea?.zoom ?? 0
		let consulted = consultedStop
		var marks: [StopMark] = []
		if showsStops(at: zoom) {
			let showsPoints = showsStopPoints(at: zoom, from: Self.stopPointsMinimumZoom)
			let showsBadges = settings.showStopLines && zoom >= Self.stopPointsMinimumZoom
			let calls = servedStopIds
			let lineIds = Set(tracedLines.map(\.id))
			for stop in live.stops.items.values {
				if stop.stopPoints.contains(where: { $0.lines.contains { lineIds.contains($0.id) } }) { continue }
				let platforms = stop.stopPoints.filter { !calls.contains(StopPoint.localId(of: $0.ref)) }
				if stop.stopPoints.isEmpty || (!showsPoints && platforms.count == stop.stopPoints.count) {
					marks.append(.init(
						ref: stop.ref, coordinate: stop.coordinate, name: stop.name, mode: stop.mode,
						labelMinimumZoom: Self.stopPointsMinimumZoom, isSelected: consulted?.isStation(stop) == true))
				}
				for point in platforms where showsPoints {
					let name = point.name ?? stop.name
					marks.append(.init(
						ref: point.ref, coordinate: point.coordinate, name: point.platformCode.map { "\(name) (\($0))" } ?? name,
						mode: point.mode ?? stop.mode, badges: showsBadges ? badges(for: point) : [],
						labelMinimumZoom: Self.stopPointsMinimumZoom, isSelected: consulted?.includes(point, of: stop) == true))
				}
			}
		}
		if let consulted, let board = consulted.board, !marks.contains(where: \.isSelected), !isOnPath(consulted) {
			marks.append(.init(
				ref: board.stopPoint?.ref ?? board.stop.ref, coordinate: board.coordinate, name: board.name, mode: board.stop.mode,
				labelMinimumZoom: Self.stopPointsMinimumZoom, isSelected: true))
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

	private var shownCalls: [Call] { settings.showJourneyStops ? tracedJourney?.journey.calls.filter { $0.coordinate != nil } ?? [] : [] }
	private var servedStopIds: Set<Substring> { Set(shownCalls.map { StopPoint.localId(of: $0.stopRef) }) }

	private func isOnPath(_ stop: ConsultedStop) -> Bool {
		shownCalls.contains(where: stop.isServed) || lineStops.contains { $0.ref == stop.stationRef }
	}

	private var callMarks: [PathStopMark] {
		guard let (journey, colors) = tracedJourney else { return [] }
		let path = activeJourney?.path
		let labelMinimumZoom = Self.stopLabelMinimumZoom(for: catalog.line(journey.lineId))
		let consulted = consultedStop
		return shownCalls.compactMap { call in
			call.coordinate.map {
				.init(
					id: "\(call.stopOrder)", ref: call.stopRef, name: call.stopName, coordinate: path?.snapped($0) ?? $0, colors: colors,
					kind: call.kind(isAdded: journey.isAdded), order: call.stopOrder, labelMinimumZoom: labelMinimumZoom,
					isSelected: consulted?.isServed(by: call) == true)
			}
		}
	}

	private static func stopLabelMinimumZoom(for line: Line?) -> Double { line?.type == .rail ? 11 : 14 }

	private var tracedLines: [Line] {
		guard settings.pathDisplay == .journeysAndLines, !sheet.isFollowing, activeJourney?.path == nil else { return [] }
		return filteredLines.filter { live.linePaths[$0.id]?.isEmpty == false }
	}

	private var lineTraces: [LineTrace] {
		tracedLines.map { .init(lineId: $0.id, colors: $0.colors, segments: live.linePaths[$0.id] ?? []) }
	}

	private var lineStops: [LineStop] {
		guard showsLineStops(at: map.visibleArea?.zoom ?? 0) else { return [] }
		let lines = tracedLines
		let consulted = consultedStop
		return live.stops.items.values.sorted { $0.ref < $1.ref }.flatMap { stop in
			lines.compactMap { line in
				let platforms = stop.stopPoints.filter { $0.lines.contains { $0.id == line.id } }
				if platforms.isEmpty { return nil }
				return .init(
					lineId: line.id, ref: stop.ref, name: stop.name, colors: line.colors, platforms: platforms.map(\.coordinate),
					labelMinimumZoom: Self.stopLabelMinimumZoom(for: line), isSelected: consulted?.isStation(stop) == true)
			}
		}
	}

	// MARK: Caméra

	private var dockedMargins: UIEdgeInsets {
		guard isDocked else { return .zero }
		return .init(top: 0, left: dockedWidth, bottom: filter == nil ? 0 : DockedFilter.reservedHeight, right: 0)
	}

	/// Plier ou déplier un iPhone Duo change la place de la fiche, qui pourrait recouvrir ce dont elle parle.
	func keepSheetSubjectVisible() {
		recenterSheetSubject()
		if followedVehicle == nil, map.tracking == .none, let center = viewport(of: sheet.top)?.center { map.reveal(center) }
	}

	private func recenterSheetSubject() {
		if let vehicle = followedVehicle { follow(vehicle) }
		recenterNearby()
	}

	private func follow(_ vehicle: FollowedVehicle) {
		map.follow(vehicle.position.coordinate, zoom: vehicle.zoom, heading: vehicle.position.bearing)
	}

	private var awaitedViewport: Viewport? {
		guard sheet.awaitingCenter == sheet.top else { return nil }
		return viewport(of: sheet.awaitingCenter)
	}

	private func viewport(of route: Route?) -> Viewport? {
		switch route {
		case .journey(let id):
			live.journeys[id]?.details.value.map { .init(center: $0.position.coordinate, zoom: 14) }
		case .stop(let ref):
			board(ref).map { .init(center: $0.coordinate, zoom: Self.consultedStopZoom) }
		default: nil
		}
	}

	private nonisolated struct FollowedVehicle: Equatable, Sendable {
		let position: Journey.Position
		let zoom: Double
	}

	private nonisolated struct SheetPlacement: Equatable, Sendable {
		let isCompact: Bool
		let isDocked: Bool
	}

	private var sheetPlacement: SheetPlacement { .init(isCompact: sheet.isCompact, isDocked: isDocked) }

	/// Rien pendant qu'on consulte un arrêt empilé sur la fiche : la carte le montre, et revient au véhicule avec elle.
	private var followedVehicle: FollowedVehicle? {
		guard sheet.isFollowing, let following = sheet.following, sheet.top == .journey(following.journeyId),
			let position = activeJourney?.details.value?.position
		else { return nil }
		return .init(position: position, zoom: following.zoom)
	}
}

import CoreLocation

/// Dernier état connu de ce que l'app suit en temps réel, positions des véhicules mises à part.
@Observable
final class LiveData {
	struct JourneyState {
		var details = Remote<Journey>.loading
		var path: JourneyPath?
		var alerts: [ServiceAlert] = []

		/// Posée au-dessus de la barre de navigation, qui en prend alors le noir.
		var showsGirouette: Bool { !details.isUnavailable }
	}

	private(set) var journeys: [String: JourneyState] = [:]
	private(set) var boards: [BoardKey: Remote<StopBoard>] = [:]
	private(set) var stopAlerts: [String: [ServiceAlert]] = [:]
	private(set) var lineAlerts: [Int: [ServiceAlert]] = [:]
	private(set) var linePaths: [Int: [[CLLocationCoordinate2D]]] = [:]
	private(set) var stops = Mirror<StopMarker>()
	private(set) var nearby = Remote<[Departure]>.loading

	/// Le tableau demandé, à défaut celui de l'autre sens : l'arrêt, lui, est le même.
	func knownBoard(_ key: BoardKey) -> StopBoard? {
		let other = BoardKey(ref: key.ref, direction: key.direction == .departures ? .arrivals : .departures)
		return boards[key]?.value ?? boards[other]?.value
	}

	func forgetStops() { stops.expectEverything() }
	func forgetNearby() { nearby = .loading }

	func apply(_ update: ServerMessage.Update) {
		if let stops = update.stops { self.stops.apply(stops) }
		for update in update.linePaths { linePaths[update.lineId] = update.path?.coordinates ?? [] }
		for update in update.lineAlerts { lineAlerts[update.lineId] = update.items }
		if let alerts = update.journeyAlerts { journeys[alerts.journeyId, default: .init()].alerts = alerts.items }
		if let update = update.journeyPaths, let paths = update.paths {
			journeys[update.journeyId, default: .init()].path = JourneyPath(ref: update.pathRef, encoded: paths)
		}
		if let update = update.journey {
			journeys[update.id, default: .init()].details.receive(update.details)
			// Un nouveau tracé remplace l'ancien quand il arrive ; une course qui n'en a plus perd le sien.
			if let details = update.details, details.pathRef == nil { journeys[update.id]?.path = nil }
		}
		if let alerts = update.stopAlerts { stopAlerts[alerts.ref] = alerts.items }
		if let update = update.stopDepartures {
			boards[.init(ref: update.ref, direction: update.direction), default: .loading].receive(update.departures)
		}
		if let update = update.nearbyDepartures { nearby = update.departures.map { .loaded($0.departures) } ?? .unavailable }
	}
}

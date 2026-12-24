import CoreLocation

@Observable
final class LiveData {
	struct JourneyState {
		var details = Remote<Journey>.loading
		var path: JourneyPath?
		var alerts: [ServiceAlert] = []
	}

	private(set) var journeys: [String: JourneyState] = [:]
	private(set) var boards: [BoardKey: Remote<StopBoard>] = [:]
	private(set) var stopAlerts: [String: [ServiceAlert]] = [:]
	private(set) var lineAlerts: [Int: [ServiceAlert]] = [:]
	private(set) var linePaths: [Int: [[CLLocationCoordinate2D]]] = [:]
	private(set) var stops = Mirror<StopMarker>()
	private(set) var nearby = Remote<[Departure]>.loading

	@ObservationIgnored private var nearbyPlace: CLLocationCoordinate2D?

	/// Les départs du lieu précédent restent affichés jusqu'à ceux du nouveau, sauf si l'on a cessé de chercher.
	func expectNearby(at place: CLLocationCoordinate2D?) {
		nearbyPlace = place
		if place == nil { nearby = .loading }
	}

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
			if let details = update.details, details.pathRef == nil { journeys[update.id]?.path = nil }
		}
		if let alerts = update.stopAlerts { stopAlerts[alerts.ref] = alerts.items }
		if let update = update.stopDepartures {
			boards[.init(ref: update.ref, direction: update.direction), default: .loading].receive(update.departures)
		}
		// Une réponse peut encore arriver pour le lieu précédent.
		if let update = update.nearbyDepartures, update.coordinate == nearbyPlace {
			nearby = update.departures.map { .loaded($0.departures) } ?? .unavailable
		}
	}
}

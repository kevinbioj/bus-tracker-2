import CoreLocation

struct Passage: Identifiable, Hashable {
	let id: Int
	let departure: Departure
	let line: Line

	func hash(into hasher: inout Hasher) { hasher.combine(id) }
}

extension Departure {
	/// L'API n'identifie pas tous les passages : la course n'est pas toujours connue, et l'heure théorique d'une
	/// course ajoutée peut changer.
	fileprivate func isSamePassage(as other: Departure) -> Bool {
		guard lineId == other.lineId, destination == other.destination, stopAreaName == other.stopAreaName else { return false }
		return aimedTime.date == other.aimedTime.date || (journeyId != nil && journeyId == other.journeyId)
	}
}

nonisolated extension Endpoint {
	/// Au plus quinze départs atteignables à pied, les plus commodes d'abord.
	fileprivate static func nearbyDepartures(around position: CLLocationCoordinate2D) -> Endpoint<NearbyDepartures> {
		.init("stops", "nearby", query: [.init("latitude", position.latitude), .init("longitude", position.longitude)])
	}
}

/// watchOS réserve les WebSockets à quelques usages (audio, appels) : la montre interroge donc l'API REST,
/// là où l'iPhone reçoit ces départs en temps réel.
@Observable
final class NearbyModel {
	private static let significantMove = 100.0

	private var loaded = Refreshed<[Passage]>()
	var passages: Remote<[Passage]> { loaded.state }
	private(set) var isPositionUnavailable = false
	private(set) var isPositionApproximate = false
	private let location = LocationService()

	@ObservationIgnored private var position: CLLocation?
	@ObservationIgnored private var searchedFrom: CLLocation?
	@ObservationIgnored private var isSearching = false
	@ObservationIgnored private var lastPassageId = 0
	@ObservationIgnored private var lines: [Int: Line] = [:]

	var isLocationDenied: Bool { location.status != .notDetermined && !location.isAuthorized }

	func follow() async {
		if loaded.isOutdated {
			loaded = .init()
			position = nil
		}
		guard await location.authorize() else { return }
		async let positions: Void = followPosition()
		await poll(every: Freshness.refreshInterval) { await search() }
		await positions
	}

	private func followPosition() async {
		do {
			for try await update in CLLocationUpdate.liveUpdates() {
				isPositionUnavailable = update.locationUnavailable
				isPositionApproximate = update.accuracyLimited
				guard let location = update.location else { continue }
				let isFirst = position == nil
				position = location
				if isFirst || searchedFrom.map({ location.distance(from: $0) > Self.significantMove }) ?? true { await search() }
			}
		} catch {
			isPositionUnavailable = true
		}
	}

	private func search() async {
		guard let position, !isSearching else { return }
		isSearching = true
		defer { isSearching = false }
		searchedFrom = position
		let found = await passages(around: position.coordinate)
		if !Task.isCancelled { loaded.receive(found) }
	}

	private func passages(around position: CLLocationCoordinate2D) async -> [Passage]? {
		guard let departures = await API.fetch(.nearbyDepartures(around: position))?.departures else { return nil }
		let unknown = Set(departures.compactMap(\.lineId)).subtracting(lines.keys)
		lines.merge(await Line.load(unknown, with: API.fetch)) { $1 }
		let found = identify(departures)
		return found.isEmpty && !departures.isEmpty ? nil : found
	}

	private func identify(_ departures: [Departure]) -> [Passage] {
		var known = passages.value ?? []
		return departures.compactMap { departure in
			guard let line = departure.lineId.flatMap({ lines[$0] }) else { return nil }
			if let index = known.firstIndex(where: { $0.departure.isSamePassage(as: departure) }) {
				return Passage(id: known.remove(at: index).id, departure: departure, line: line)
			}
			lastPassageId += 1
			return Passage(id: lastPassageId, departure: departure, line: line)
		}
	}
}

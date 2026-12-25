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

/// watchOS réserve les WebSockets à quelques usages (audio, appels) : la montre interroge donc l'API REST,
/// là où l'iPhone reçoit ces départs en temps réel.
@Observable
final class NearbyModel {
	private static let refreshInterval = 15.0
	/// Déplacement, en mètres, au-delà duquel chercher sans attendre.
	private static let significantMove = 100.0
	/// Âge, en secondes, au-delà duquel des passages non rafraîchis ne valent plus d'être montrés.
	private static let maximumAge = 120.0

	private(set) var passages = Remote<[Passage]>.loading
	private(set) var isPositionUnavailable = false
	private(set) var isPositionApproximate = false
	private let location = LocationService()

	@ObservationIgnored private var position: CLLocation?
	@ObservationIgnored private var searchedFrom: CLLocation?
	@ObservationIgnored private var loadedAt = Date.distantPast
	@ObservationIgnored private var isSearching = false
	@ObservationIgnored private var lastPassageId = 0
	@ObservationIgnored private var lines: [Int: Line] = [:]

	var isLocationDenied: Bool { location.status != .notDetermined && !location.isAuthorized }
	private var isOutdated: Bool { loadedAt.timeIntervalSinceNow < -Self.maximumAge }

	/// Jusqu'à l'annulation de la tâche.
	func follow() async {
		if isOutdated {
			passages = .loading
			// Celle d'avant la mise en veille peut être à l'autre bout de la ville.
			position = nil
		}
		guard await location.authorize() else { return }
		async let positions: Void = followPosition()
		await poll(every: Self.refreshInterval) { await search() }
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
		guard !Task.isCancelled else { return }
		if let found {
			passages = .loaded(found)
			loadedAt = .now
		} else if isOutdated {
			passages = .unavailable
		}
	}

	private func passages(around position: CLLocationCoordinate2D) async -> [Passage]? {
		guard let departures = await API.fetch(.nearbyDepartures(around: position))?.departures else { return nil }
		await loadLines(departures.compactMap(\.lineId))
		let found = identify(departures)
		// Sans aucune ligne, la liste passerait à tort pour vide.
		return found.isEmpty && !departures.isEmpty ? nil : found
	}

	/// Un passage déjà affiché garde son identifiant, sans quoi sa carte sortirait de la liste pour y rentrer aussitôt.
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

	private func loadLines(_ ids: [Int]) async {
		await withTaskGroup(of: Line?.self) { group in
			for id in Set(ids) where lines[id] == nil { group.addTask { await API.fetch(.line(id)) } }
			for await line in group { if let line { lines[line.id] = line } }
		}
	}
}

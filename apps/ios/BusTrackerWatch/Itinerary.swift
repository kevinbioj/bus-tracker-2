import Foundation

/// Ce que la montre retient d'une course : sa desserte.
nonisolated struct JourneyCalls: Decodable, Sendable {
	@Defaulted var calls: [Call]
	@Defaulted var isAdded: Bool
}

nonisolated extension Departure {
	/// Desserte de la course suivie, à défaut celle de l'horaire théorique. Rien si l'API ne désigne ni l'une ni l'autre.
	var callsEndpoint: Endpoint<JourneyCalls>? {
		if let trackedJourneyId { return .init("vehicle-journeys", trackedJourneyId) }
		guard let stopAreaRef, let journeyRef, let serviceDate else { return nil }
		return .init(
			"stops", stopAreaRef, "journey-calls", query: [.init("journeyRef", journeyRef), .init("serviceDate", serviceDate)])
	}
}

/// Desserte d'une course à partir de l'arrêt où l'on y monte.
@Observable
final class Itinerary {
	private static let refreshInterval = 15.0
	private static let maximumAge = 120.0

	private(set) var journey = Remote<JourneyCalls>.loading
	private(set) var boardingOrder: Int?
	private var isTracked = false
	/// Retard annoncé à l'arrêt, s'il a du temps réel.
	private var delay: TimeInterval?
	@ObservationIgnored private var loadedAt = Date.distantPast

	/// Jusqu'à l'annulation de la tâche. Le départ est relu à chaque fois : une course théorique peut être prise en
	/// charge entre-temps par un véhicule, et l'identifiant d'une course suivie changer avec lui.
	func follow(_ departure: () -> Departure) async {
		await poll(every: Self.refreshInterval) {
			let departure = departure()
			let isTracked = departure.trackedJourneyId != nil
			delay = departure.expectedTime.map { $0.date.timeIntervalSince(departure.aimedTime.date) }
			// L'horaire théorique, lui, ne change pas.
			if !isTracked, !self.isTracked, journey.value != nil { return }
			guard let endpoint = departure.callsEndpoint else { return }
			let found = await API.fetch(endpoint)
			guard !Task.isCancelled else { return }
			if let found, !found.calls.isEmpty {
				if boardingOrder == nil { boardingOrder = Self.boardingOrder(of: departure, in: found.calls) }
				journey = .loaded(found)
				self.isTracked = isTracked
				loadedAt = .now
			} else if loadedAt.timeIntervalSinceNow < -Self.maximumAge {
				journey = .unavailable
			}
		}
	}

	/// L'API retire d'une course suivie les arrêts à mesure qu'ils sont desservis ; d'une course théorique, seule l'heure
	/// dit ceux qui le sont.
	func calls(at date: Date) -> [Call] {
		let calls = (journey.value?.calls ?? []).filter { $0.stopOrder >= boardingOrder ?? 0 }
		if isTracked { return calls }
		return calls.map { call in delay.map(call.delayed(by:)) ?? call }.filter { $0.departure.best.date > date.addingTimeInterval(-60) }
	}

	func hasLeftOrigin(at date: Date) -> Bool {
		guard let first = journey.value?.calls.first else { return false }
		guard isTracked else { return first.stopOrder != boardingOrder && first.departure.best.date <= date }
		// Même règle que `Journey.hasLeftOrigin(along:)`, sans le tracé, que la montre ne télécharge pas : au rang 1, qui est
		// le terminus de départ de certaines sources, c'est la distance qui tranche.
		return first.stopOrder > 1 || (first.stopOrder == 1 && (first.distanceTraveled ?? 0) > 60)
	}

	private static func boardingOrder(of departure: Departure, in calls: [Call]) -> Int? {
		// Une boucle passe deux fois au même arrêt, que seule l'heure départage. Le quai du tableau et celui de la course
		// peuvent aussi venir de deux sources qui ne les référencent pas pareil.
		let sameStop = calls.filter { $0.stopRef == departure.stopRef }
		let candidates = sameStop.isEmpty ? calls.filter { $0.stopName == departure.stopName } : sameStop
		let call = candidates.first { $0.departure.aimed.date == departure.aimedTime.date } ?? candidates.first
		return (call ?? calls.first { $0.departure.best.date >= departure.time.date })?.stopOrder
	}
}

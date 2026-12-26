import Foundation

nonisolated extension Departure {
	/// Desserte de la course suivie, à défaut celle de l'horaire théorique. Rien si l'API ne désigne ni l'une ni l'autre.
	var callsEndpoint: Endpoint<JourneyCalls>? {
		if let trackedJourneyId { return .init("vehicle-journeys", trackedJourneyId) }
		return stopAreaRef.flatMap(scheduledCalls(from:))
	}
}

/// Desserte d'une course à partir de l'arrêt où l'on y monte.
@Observable
final class Itinerary {
	private(set) var journey = Remote<JourneyCalls>.loading
	private(set) var boardingOrder: Int?
	private var isTracked = false
	private var departure: Departure?
	@ObservationIgnored private var loadedAt = Date.distantPast

	/// Jusqu'à l'annulation de la tâche. Le départ est relu à chaque fois : une course théorique peut être prise en
	/// charge entre-temps par un véhicule, et l'identifiant d'une course suivie changer avec lui.
	func follow(_ departure: () -> Departure) async {
		await poll(every: Freshness.refreshInterval) {
			let departure = departure()
			let isTracked = departure.trackedJourneyId != nil
			self.departure = departure
			// L'horaire théorique, lui, ne change pas.
			if !isTracked, !self.isTracked, journey.value != nil { return }
			guard let endpoint = departure.callsEndpoint else { return }
			let found = await API.fetch(endpoint)
			guard !Task.isCancelled else { return }
			if let found, !found.calls.isEmpty {
				if boardingOrder == nil { boardingOrder = departure.order(in: found.calls) }
				journey = .loaded(found)
				self.isTracked = isTracked
				loadedAt = .now
			} else if loadedAt.timeIntervalSinceNow < -Freshness.maximumAge {
				journey = .unavailable
			}
		}
	}

	/// L'API retire d'une course suivie les arrêts à mesure qu'ils sont desservis ; d'une course théorique, seule l'heure
	/// dit ceux qui le sont.
	func calls(at date: Date) -> [Call] {
		guard let journey = journey.value, let departure else { return [] }
		let calls = isTracked
			? journey.calls
			: journey.announced(by: departure, boardingOrder: boardingOrder).filter { !$0.departure.best.hasPassed(at: date) }
		return calls.filter { $0.stopOrder >= boardingOrder ?? 0 }
	}

	func hasLeftOrigin(at date: Date) -> Bool {
		guard let first = journey.value?.calls.first else { return false }
		// Celle du GTFS, faute du tracé que la montre ne télécharge pas : son unité varie d'un réseau à l'autre, elle ne départage
		// donc que le rang 1.
		if isTracked { return first.stopOrder > 1 || first.isBeyondOrigin(at: first.distanceTraveled) }
		return first.stopOrder != boardingOrder && first.departure.best.date <= date
	}
}

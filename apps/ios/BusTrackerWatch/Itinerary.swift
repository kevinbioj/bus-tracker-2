import Foundation

nonisolated extension Departure {
	var callsEndpoint: Endpoint<JourneyCalls>? {
		if let trackedJourneyId { return .init("vehicle-journeys", trackedJourneyId) }
		guard let stopAreaRef else { return nil }
		return JourneyDate(journeyRef, on: serviceDate)?.scheduledCalls(from: stopAreaRef)
	}
}

@Observable
final class Itinerary {
	private var loaded = Refreshed<JourneyCalls>()
	var journey: Remote<JourneyCalls> { loaded.state }
	private(set) var boardingOrder: Int?
	private var isTracked = false

	/// Jusqu'à l'annulation de la tâche. Le départ est relu à chaque fois : une course théorique peut être prise en
	/// charge entre-temps par un véhicule, et l'identifiant d'une course suivie changer avec lui.
	func follow(_ departure: () -> Departure) async {
		await poll(every: Freshness.refreshInterval) {
			let departure = departure()
			let isTracked = departure.trackedJourneyId != nil
			if !isTracked, !self.isTracked, journey.value != nil { return }
			guard let endpoint = departure.callsEndpoint else { return }
			let found = await API.fetch(endpoint)
			guard !Task.isCancelled else { return }
			let known = found.flatMap { $0.calls.isEmpty ? nil : $0 }
			if let known {
				if boardingOrder == nil { boardingOrder = departure.order(in: known.calls) }
				self.isTracked = isTracked
			}
			loaded.receive(known)
		}
	}

	/// L'API retire d'une course suivie les arrêts à mesure qu'ils sont desservis ; d'une course théorique, seule l'heure
	/// dit ceux qui le sont.
	func calls(at date: Date, announcedBy departure: Departure) -> [Call] {
		guard let journey = journey.value else { return [] }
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

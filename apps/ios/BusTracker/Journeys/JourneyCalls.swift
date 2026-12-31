import Foundation

nonisolated struct JourneyCalls: Decodable, Sendable {
	@Defaulted var calls: [Call] = []
	@Defaulted var isAdded = false
	@Lossy var fares: JourneyFares?

	/// Desserte théorique telle que l'annonce un départ : le retard connu à son arrêt y vaut pour les suivants, comme dans le
	/// GTFS-RT, mais pas pour ceux d'avant. L'heure réelle que l'API donne pour un arrêt prime sur lui.
	func announced(by departure: Departure, boardingOrder: Int?) -> [Call] {
		calls.map { call in
			if departure.canceled || (departure.isSkipped && call.stopOrder == boardingOrder) { return call.skipped }
			guard call.departure.expected == nil, let delay = departure.delay, call.stopOrder >= boardingOrder ?? 0 else { return call }
			return call.delayed(by: delay)
		}
	}

	var unlessEmpty: JourneyCalls? { calls.isEmpty ? nil : self }

	func recalling(_ known: JourneyCalls?) -> JourneyCalls {
		guard let known else { return self }
		let knownCalls = Dictionary(known.calls.map { ($0.stopOrder, $0) }) { first, _ in first }
		return .init(calls: calls.map { $0.recalling(knownCalls[$0.stopOrder]) }, isAdded: isAdded, fares: fares ?? known.fares)
	}
}

nonisolated struct JourneyDate: Hashable, Sendable {
	private let journeyRef: String
	private let serviceDate: String

	init?(_ journeyRef: String?, on serviceDate: String?) {
		guard let journeyRef, let serviceDate else { return nil }
		self.journeyRef = journeyRef
		self.serviceDate = serviceDate
	}

	var query: [URLQueryItem] { [.init("journeyRef", journeyRef), .init("serviceDate", serviceDate)] }

	/// L'arrêt, station ou quai de la course, dit au serveur à quelle source la demander.
	func scheduledCalls(from stopRef: String) -> Endpoint<JourneyCalls> {
		.init("stops", stopRef, "journey-calls", query: query)
	}
}

nonisolated extension Departure {
	var date: JourneyDate? { .init(journeyRef, on: serviceDate) }
	fileprivate var delay: TimeInterval? { expectedTime.map { $0.date.timeIntervalSince(aimedTime.date) } }

	func order(in calls: [Call]) -> Int? {
		// Une boucle passe deux fois au même arrêt, que seule l'heure départage. Le quai du tableau et celui de la course
		// peuvent aussi venir de deux sources qui ne les référencent pas pareil.
		let sameStop = calls.filter { $0.stopRef == stopRef }
		let candidates = sameStop.isEmpty ? calls.filter { $0.stopName == stopName } : sameStop
		let call = candidates.first { $0.departure.aimed.date == aimedTime.date } ?? candidates.first
		return (call ?? calls.first { $0.departure.best.date >= time.date })?.stopOrder
	}
}

import Foundation

nonisolated struct JourneyCalls: Decodable, Sendable {
	@Defaulted var calls: [Call] = []
	@Defaulted var isAdded = false

	/// Desserte théorique telle que l'annonce un départ : le retard connu à son arrêt y vaut pour les suivants, comme dans le
	/// GTFS-RT, mais pas pour ceux d'avant. L'heure réelle que l'API donne pour un arrêt prime sur lui.
	func announced(by departure: Departure, boardingOrder: Int?) -> [Call] {
		calls.map { call in
			if departure.canceled || (departure.isSkipped && call.stopOrder == boardingOrder) { return call.skipped }
			guard call.departure.expected == nil, let delay = departure.delay, call.stopOrder >= boardingOrder ?? 0 else { return call }
			return call.delayed(by: delay)
		}
	}

	func recalling(_ known: JourneyCalls?) -> JourneyCalls {
		guard let known else { return self }
		let knownCalls = Dictionary(known.calls.map { ($0.stopOrder, $0) }) { first, _ in first }
		return .init(calls: calls.map { $0.recalling(knownCalls[$0.stopOrder]) }, isAdded: isAdded)
	}
}

/// Course d'une date donnée, telle que l'horaire théorique la désigne.
nonisolated struct JourneyDate: Hashable, Sendable {
	private let journeyRef: String
	private let serviceDate: String

	init?(_ journeyRef: String?, on serviceDate: String?) {
		guard let journeyRef, let serviceDate else { return nil }
		self.journeyRef = journeyRef
		self.serviceDate = serviceDate
	}

	/// Desserte théorique entière. L'arrêt, station ou quai de la course, dit au serveur à quelle source la demander.
	func scheduledCalls(from stopRef: String) -> Endpoint<JourneyCalls> {
		.init("stops", stopRef, "journey-calls", query: [.init("journeyRef", journeyRef), .init("serviceDate", serviceDate)])
	}
}

nonisolated extension Departure {
	fileprivate var delay: TimeInterval? { expectedTime.map { $0.date.timeIntervalSince(aimedTime.date) } }

	/// Desserte théorique d'une course que personne ne suit, demandée à la station ou au quai d'où elle part. Rien si l'API
	/// ne désigne pas la course.
	func scheduledCalls(from stopRef: String) -> Endpoint<JourneyCalls>? {
		JourneyDate(journeyRef, on: serviceDate)?.scheduledCalls(from: stopRef)
	}

	func order(in calls: [Call]) -> Int? {
		// Une boucle passe deux fois au même arrêt, que seule l'heure départage. Le quai du tableau et celui de la course
		// peuvent aussi venir de deux sources qui ne les référencent pas pareil.
		let sameStop = calls.filter { $0.stopRef == stopRef }
		let candidates = sameStop.isEmpty ? calls.filter { $0.stopName == stopName } : sameStop
		let call = candidates.first { $0.departure.aimed.date == aimedTime.date } ?? candidates.first
		return (call ?? calls.first { $0.departure.best.date >= time.date })?.stopOrder
	}
}

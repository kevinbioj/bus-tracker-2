import Foundation

/// Ce qu'on retient d'une course dont seuls les arrêts comptent.
nonisolated struct JourneyCalls: Decodable, Sendable {
	@Defaulted var calls: [Call]
	@Defaulted var isAdded: Bool
}

nonisolated extension Departure {
	/// Retard annoncé à l'arrêt, s'il a du temps réel.
	var delay: TimeInterval? { expectedTime.map { $0.date.timeIntervalSince(aimedTime.date) } }

	/// Desserte théorique d'une course que personne ne suit, demandée à la station ou au quai d'où elle part. Rien si l'API
	/// ne désigne pas la course.
	func scheduledCalls(from stopRef: String) -> Endpoint<JourneyCalls>? {
		guard let journeyRef, let serviceDate else { return nil }
		return .init("stops", stopRef, "journey-calls", query: [.init("journeyRef", journeyRef), .init("serviceDate", serviceDate)])
	}

	/// Rang de cet arrêt dans la desserte de la course.
	func order(in calls: [Call]) -> Int? {
		// Une boucle passe deux fois au même arrêt, que seule l'heure départage. Le quai du tableau et celui de la course
		// peuvent aussi venir de deux sources qui ne les référencent pas pareil.
		let sameStop = calls.filter { $0.stopRef == stopRef }
		let candidates = sameStop.isEmpty ? calls.filter { $0.stopName == stopName } : sameStop
		let call = candidates.first { $0.departure.aimed.date == aimedTime.date } ?? candidates.first
		return (call ?? calls.first { $0.departure.best.date >= time.date })?.stopOrder
	}
}

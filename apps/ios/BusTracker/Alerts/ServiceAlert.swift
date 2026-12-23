import Foundation

nonisolated struct ServiceAlert: Decodable, Equatable, Sendable, Identifiable {
	struct Period: Decodable, Equatable, Sendable {
		let start: Timestamp?
		let end: Timestamp?

		var isCurrent: Bool { (start?.date ?? .distantPast) <= .now && (end?.date ?? .distantFuture) > .now }
	}

	struct Translation: Decodable, Equatable, Sendable {
		let text: String
		let language: String?
	}

	let id: String
	let effect: String?
	@Defaulted private var activePeriods: [Period]
	@Defaulted private var communicationPeriods: [Period]
	@Defaulted private var impactPeriods: [Period]
	let header: [Translation]
	@Defaulted var description: [Translation]
	@Defaulted var url: [Translation]

	/// La période en cours, à défaut la première annoncée.
	var period: Period? {
		let periods = [impactPeriods, communicationPeriods, activePeriods].first { !$0.isEmpty } ?? []
		return periods.first(where: \.isCurrent) ?? periods.first
	}
}

nonisolated extension [ServiceAlert.Translation] {
	/// Le français, à défaut la traduction sans langue, à défaut la première venue.
	var localized: String? {
		(first { $0.language?.lowercased().hasPrefix("fr") == true } ?? first { $0.language == nil } ?? first)?.text
	}
}

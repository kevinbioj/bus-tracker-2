import Foundation

nonisolated struct ServiceAlert: Decodable, Equatable, Sendable, Identifiable {
	struct Period: Decodable, Equatable, Sendable {
		let start: Timestamp?
		let end: Timestamp?

		var isPast: Bool { (end?.date ?? .distantFuture) <= .now }
	}

	enum Effect: String, Decodable, Sendable {
		case noService = "NO_SERVICE", reducedService = "REDUCED_SERVICE", significantDelays = "SIGNIFICANT_DELAYS", detour = "DETOUR"
		case additionalService = "ADDITIONAL_SERVICE", modifiedService = "MODIFIED_SERVICE", stopMoved = "STOP_MOVED"
		case noEffect = "NO_EFFECT", accessibilityIssue = "ACCESSIBILITY_ISSUE"
	}

	struct Translation: Decodable, Equatable, Sendable, Localizable {
		let text: String
		let language: String?
	}

	struct Image: Decodable, Equatable, Sendable, Localizable {
		let url: String
		let language: String?
	}

	static let symbol = "exclamationmark.triangle.fill"

	let id: String
	@Lossy var effect: Effect?
	private let relevance: Int?
	@Defaulted private var activePeriods: [Period]
	@Defaulted private var communicationPeriods: [Period]
	@Defaulted private var impactPeriods: [Period]
	let header: [Translation]
	@Defaulted var description: [Translation]
	@Defaulted var url: [Translation]
	@Defaulted private var image: [Image]
	@Defaulted var imageAlternativeText: [Translation]

	/// Réunit les alertes de plusieurs lignes, que le serveur ne trie que ligne par ligne.
	static func merged(_ lists: [[ServiceAlert]]) -> [ServiceAlert] {
		lists.joined().sorted { ($0.relevance ?? 0) > ($1.relevance ?? 0) }.uniqued(by: \.id)
	}

	var period: Period? {
		let periods = [impactPeriods, communicationPeriods, activePeriods].first { !$0.isEmpty } ?? []
		return periods.filter { !$0.isPast }.min { ($0.start?.date ?? .distantPast) < ($1.start?.date ?? .distantPast) }
	}

	/// iOS refuse le HTTP simple : comme un navigateur sur le site, on tente la même adresse en HTTPS.
	var imageHref: String? {
		let href = image.preferred?.url.replacing(/(?i)^http:/, with: "https:")
		return href?.hasPrefix("https://") == true ? href : nil
	}
}

nonisolated struct ServiceAlerts: Decodable, Sendable {
	let items: [ServiceAlert]
}

nonisolated extension JourneyDate {
	func alerts(lineId: Int, direction: JourneyDirection?) -> Endpoint<ServiceAlerts> {
		.init("lines", "\(lineId)", "journey-alerts", query: query + (direction.map { [.init("direction", $0.rawValue)] } ?? []))
	}
}

nonisolated protocol Localizable {
	var language: String? { get }
}

nonisolated extension Array where Element: Localizable {
	var preferred: Element? {
		first { $0.language?.lowercased().split(whereSeparator: { "-_".contains($0) }).first.map(String.init) == Locale.interfaceLanguage } ?? first { $0.language == nil } ?? first
	}
}

nonisolated extension [ServiceAlert.Translation] {
	var localized: String? { preferred?.text }
}

import Foundation

nonisolated struct Region: Decodable, Identifiable, Equatable, Sendable {
	let id: Int
	let name: String
	let sortOrder: Int
}

nonisolated struct Network: Decodable, Identifiable, Equatable, Sendable {
	enum ActivityLevel: String, OpenEnum, Sendable {
		case line = "LINE", journey = "JOURNEY", journeyCalls = "JOURNEY_CALLS"
		static let unknown = line
	}

	let id: Int
	let name: String
	let authority: String?
	private let countryCode: String?
	private let timezone: String?
	let logoHref: String?
	let darkModeLogoHref: String?
	let color: String?
	let hasVehiclesFeature: Bool
	let activityLevel: ActivityLevel?
	let regionId: Int?
	/// Longitude, latitude et zoom.
	let embedMapCenter: [Double]?
	let operators: [Operator]?
	/// Absentes tant que le réseau n'est connu que par la liste des réseaux.
	var lines: [Line]?

	var country: String { countryCode ?? "FR" }
	var timeZone: TimeZone { timezone.flatMap(TimeZone.init(identifier:)) ?? .current }

	func matches(_ query: String) -> Bool { "\(name) \(authority ?? "")".matches(query) }

	/// Un mot plus court (« de », « en ») ne suffit pas à désigner un réseau.
	private static let minimumNameWordLength = 3

	/// Ce que la recherche demande à ce réseau : « 15 » pour « LiA 15 ». Rien si elle ne le nomme pas, ou ne dit rien d'autre.
	func request(in query: String) -> String? {
		let words = query.searchWords, nameWords = Set(name.searchWords)
		guard words.contains(where: { $0.count >= Self.minimumNameWordLength && nameWords.contains($0) }) else { return nil }
		let others = words.filter { !nameWords.contains($0) }
		return others.isEmpty ? nil : others.joined(separator: " ")
	}
}

nonisolated struct Operator: Decodable, Identifiable, Equatable, Sendable {
	let id: Int
	let name: String
}

nonisolated extension Endpoint {
	static var networks: Endpoint<[Network]> { .init("networks") }
	static var regions: Endpoint<[Region]> { .init("regions") }

	/// Lignes et exploitants compris.
	static func network(_ id: Int) -> Endpoint<Network> {
		.init("networks", "\(id)", query: [.init("withDetails", true)])
	}
}

import Foundation

nonisolated struct Region: Decodable, Identifiable, Equatable, Sendable {
	private enum CodingKeys: String, CodingKey { case id, sortOrder, localizedNames, defaultName = "name" }

	let id: Int
	let sortOrder: Int
	private let defaultName: String
	private let localizedNames: [String: String]?

	var name: String { localizedNames?[Locale.interfaceLanguage] ?? defaultName }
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

	private var searchedText: String { "\(name) \(authority ?? "")" }

	func matches(_ query: String) -> Bool { searchedText.matches(query) }

	private static let minimumNameWordLength = 3

	/// Trop de réseaux les portent, surtout par leur autorité, pour qu'ils en désignent un.
	private static let genericWords: Set<String> = [
		"agglo", "agglomeration", "agglopole", "communaute", "communes", "departement", "eurometropole", "metropole", "mixte",
		"mobilites", "region", "sncf", "syndicat", "territoire", "territoires", "urbaine", "ville", "voyageurs",
		"bassin", "centre", "cote", "cœur", "france", "grand", "ile", "nord", "pays", "saint", "sud", "val",
		"avec", "des", "les", "sur",
	]

	/// Ce que la recherche demande à ce réseau : « 15 » pour « LiA 15 » ou « 15 Le Havre ».
	func request(in query: String) -> String? {
		let words = query.searchWords, nameWords = Set(searchedText.searchWords)
		let isNamed = words.contains {
			$0.count >= Self.minimumNameWordLength && nameWords.contains($0) && !Self.genericWords.contains($0)
		}
		guard isNamed else { return nil }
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

	static func network(_ id: Int) -> Endpoint<Network> {
		.init("networks", "\(id)", query: [.init("withDetails", true)])
	}
}

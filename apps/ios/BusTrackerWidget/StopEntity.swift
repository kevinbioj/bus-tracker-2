import AppIntents

nonisolated struct StopEntity: AppEntity {
	static let typeDisplayRepresentation: TypeDisplayRepresentation = "Arrêt"
	static let defaultQuery = StopQuery()

	/// Référence de la station.
	let id: String
	let name: String
	/// Les homonymes sont nombreux d'un réseau à l'autre.
	let networks: String?

	var displayRepresentation: DisplayRepresentation {
		.init(title: "\(name)", subtitle: networks.map { "\($0)" })
	}
}

nonisolated struct StopQuery: EntityStringQuery {
	private static let minimumLength = 2

	/// iOS ne retient que la référence, et la résout à chaque rafraîchissement : sans réseau, ou si la station manque un
	/// moment à l'appel, l'omettre effacerait le choix de l'utilisateur.
	func entities(for refs: [String]) async -> [StopEntity] {
		let found = await Self.describe(API.fetchOrRecall(.stops(refs))?.items ?? [])
		return refs.map { ref in found.first { $0.id == ref } ?? .init(id: ref, name: "Arrêt", networks: nil) }
	}

	func entities(matching query: String) async -> [StopEntity] {
		let query = query.trimmingCharacters(in: .whitespaces)
		guard query.count >= Self.minimumLength else { return await suggestedEntities() }
		let found = await API.fetch(.stops(named: query, countries: WidgetSettings.current.countries, near: nil))
		return await Self.describe(found?.items ?? [])
	}

	/// Les favoris de l'app.
	func suggestedEntities() async -> [StopEntity] {
		let refs = WidgetSettings.current.favoriteStops
		guard !refs.isEmpty, let found = await API.fetch(.stops(refs.sorted().prefix(100))) else { return [] }
		return await Self.describe(found.items.sorted { $0.name.isOrdered(before: $1.name) })
	}

	private static func describe(_ stops: [StopResult]) async -> [StopEntity] {
		if stops.isEmpty { return [] }
		let names = await NetworkName.load()
		return stops.map { stop in
			let networks = stop.networks.compactMap { names[$0.id] }
			return .init(id: stop.ref, name: stop.name, networks: networks.isEmpty ? nil : networks.joined(separator: ", "))
		}
	}
}

/// `Network` entraîne les logos, donc WebKit, qu'une extension ne peut pas lancer.
nonisolated struct NetworkName: Decodable, Sendable {
	private let id: Int
	private let name: String

	static func load() async -> [Int: String] {
		Dictionary((await API.fetch(.networkNames) ?? []).map { ($0.id, $0.name) }) { first, _ in first }
	}
}

private nonisolated extension Endpoint {
	static var networkNames: Endpoint<[NetworkName]> { .init("networks") }
}

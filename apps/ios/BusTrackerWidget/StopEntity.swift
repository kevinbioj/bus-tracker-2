import AppIntents
import CoreLocation

nonisolated struct StopEntity: AppEntity {
	static let typeDisplayRepresentation: TypeDisplayRepresentation = "Arrêt"
	static let defaultQuery = StopQuery()
	private static let maximumNetworksLength = 36

	/// Référence de la station.
	let id: String
	let name: String
	/// Les homonymes sont nombreux d'un réseau à l'autre. Le principal d'abord.
	var networks: [String] = []
	/// Numéros des lignes, tous réseaux mêlés.
	var lines: [String] = []
	/// En mètres, depuis l'utilisateur. Seulement parmi les arrêts proposés, et si sa position est connue.
	var distance: Double?

	/// Châtelet en a onze. iOS coupe le sous-titre à deux rangées : les citer tous chasserait la distance et les lignes.
	private var networkLabel: String? {
		guard let first = networks.first else { return nil }
		let all = networks.joined(separator: ", ")
		return networks.count > 1 && all.count > Self.maximumNetworksLength ? "\(first) +\(networks.count - 1)" : all
	}

	private var subtitle: String? {
		let origin = [networkLabel, distance?.distanceLabel].compactMap(\.self).joined(separator: " · ")
		let rows = [origin, lines.joined(separator: ", ")].filter { !$0.isEmpty }
		return rows.isEmpty ? nil : rows.joined(separator: "\n")
	}

	var displayRepresentation: DisplayRepresentation {
		.init(title: "\(name)", subtitle: subtitle.map { "\($0)" })
	}
}

nonisolated struct StopQuery: EntityStringQuery {
	/// iOS ne retient que la référence, et la résout à chaque rafraîchissement : sans réseau, ou si la station manque un
	/// moment à l'appel, l'omettre effacerait le choix de l'utilisateur.
	func entities(for refs: [String]) async -> [StopEntity] {
		let found = await Self.describe(API.fetchOrRecall(.stops(refs))?.items ?? [])
		return refs.map { ref in found.first { $0.id == ref } ?? .init(id: ref, name: "Arrêt") }
	}

	func entities(matching query: String) async -> [StopEntity] {
		guard let name = StopName(query) else { return await suggestedEntities() }
		let position = await UserPosition.current()
		let found = await API.fetch(
			.stops(named: name, countries: WidgetSettings.current.countries, near: position?.coordinate))
		// Sans ligne connue, il n'y aurait ensuite rien à choisir, et iOS referme sans rien dire une liste vide.
		return await Self.describe((found?.items ?? []).filter { !$0.lines.isEmpty }, from: position)
	}

	/// Les favoris de l'app, par ordre alphabétique si la position est inconnue.
	func suggestedEntities() async -> [StopEntity] {
		let refs = WidgetSettings.current.favoriteStops
		if refs.isEmpty { return [] }
		// Ensemble : iOS n'ouvre la liste qu'une fois remplie.
		async let position = UserPosition.current()
		async let names = NetworkNames.shared.load()
		guard let found = await API.fetchOrRecall(.stops(refs)) else { return [] }
		_ = await names
		return await Self.describe(found.items.sorted { $0.name.isOrdered(before: $1.name) }, from: position)
	}

	/// Du plus proche au plus lointain. L'API, elle, fait passer la ressemblance du nom avant la distance.
	private static func describe(_ stops: [StopResult], from position: CLLocation?) async -> [StopEntity] {
		let entities = await describe(stops)
		guard let position else { return entities }
		return zip(stops, entities)
			.map { stop, entity in
				var entity = entity
				entity.distance = position.distance(from: .init(latitude: stop.latitude, longitude: stop.longitude))
				return entity
			}
			.sorted { ($0.distance ?? .infinity) < ($1.distance ?? .infinity) }
	}

	private static func describe(_ stops: [StopResult]) async -> [StopEntity] {
		if stops.isEmpty { return [] }
		await FoundStops.shared.remember(stops)
		let names = await NetworkNames.shared.load()
		return stops.map { stop in
			.init(
				id: stop.ref, name: stop.name, networks: stop.networks.compactMap { names[$0.id] },
				lines: stop.lines.map(\.shortNumber).uniqued(by: \.self))
		}
	}
}

/// La recherche donne déjà les lignes de l'arrêt. Le redemander à l'API pour les proposer échouerait parfois, et iOS
/// referme sans rien dire une liste vide.
actor FoundStops {
	static let shared = FoundStops()
	private var stops: [String: StopResult] = [:]

	func remember(_ found: [StopResult]) {
		for stop in found where !stop.lines.isEmpty { stops[stop.ref] = stop }
	}

	func find(_ ref: String) async -> StopResult? {
		if let stop = stops[ref] { return stop }
		return await API.fetchOrRecall(.stops([ref]))?.items.first
	}
}

/// Demandés à chaque lettre tapée, alors qu'ils ne changent presque jamais.
actor NetworkNames {
	static let shared = NetworkNames()
	private var loading: Task<[Int: String], Never>?

	func load() async -> [Int: String] {
		let task = loading ?? Task {
			Dictionary((await API.fetchOrRecall(.networks) ?? []).map { ($0.id, $0.name) }) { first, _ in first }
		}
		loading = task
		let names = await task.value
		if names.isEmpty { loading = nil }
		return names
	}
}

import AppIntents

/// Une ligne dans une direction, à la station choisie.
nonisolated struct DirectionEntity: AppEntity {
	static let typeDisplayRepresentation: TypeDisplayRepresentation = "Ligne"
	static let defaultQuery = DirectionQuery()

	let id: String
	let direction: LineDirection
	/// Seulement à une station que plusieurs réseaux desservent, où deux lignes peuvent porter le même numéro.
	var network: String?
	var icon: Data?

	/// Sans la ligne, que dit déjà le pictogramme.
	private var title: String {
		let names = Terminus.names(of: direction.destinations)
		return names.isEmpty
			? "Toutes directions" : Set(names.values).sorted { $0.isOrdered(before: $1) }.joined(separator: " / ")
	}

	var displayRepresentation: DisplayRepresentation {
		.init(title: "\(title)", subtitle: network.map { "\($0)" }, image: icon.map { .init(data: $0) })
	}
}

/// Direction d'une ligne, telle que `DirectionGroups` la déduit de ses départs.
nonisolated struct LineDirection: Codable, Sendable {
	private static let key = "line-directions"
	private static let separator: Character = "|"

	let stop: String
	let line: Int
	/// Aucun quand rien n'annonce les directions de la ligne : elle vaut alors pour toutes.
	var platforms: [String] = []
	var destinations: [String] = []
	/// Seulement si l'autre sens part du même quai, qui ne suffit alors plus à les distinguer.
	var direction: JourneyDirection?

	/// Sans les destinations, qui varient au fil de la journée : un choix doit rester reconnu.
	var id: String {
		([stop, "\(line)", platforms.first ?? ""] + (direction.map { [$0.rawValue] } ?? [])).joined(separator: String(Self.separator))
	}

	/// Parmi les départs de ses quais.
	func includes(_ departure: Departure) -> Bool {
		guard departure.lineId == line else { return false }
		return direction == nil || departure.direction == nil || departure.direction == direction
	}

	/// iOS ne retient que la référence. Le détail relevé lors du choix évite de réinterroger l'API à chaque rafraîchissement.
	static func recall(_ ids: [String]) -> [LineDirection] {
		let known = stored
		return ids.compactMap { known[$0] ?? .init(id: $0) }
	}

	static func remember(_ directions: [LineDirection]) {
		let all = stored.merging(directions.map { ($0.id, $0) }) { _, new in new }
		AppGroup.defaults?.set(try? JSONEncoder().encode(all), forKey: key)
	}

	private static var stored: [String: LineDirection] {
		AppGroup.defaults?.data(forKey: key).flatMap { try? JSONDecoder().decode([String: LineDirection].self, from: $0) } ?? [:]
	}

	/// Celles que révèlent les départs des deux prochaines heures.
	static func load(_ line: Int, at stop: String) async -> [LineDirection] {
		let departures = await API.fetch(.departures(from: stop, lines: [line]))?.departures ?? []
		// Un arrêt provisoire ne sera bientôt plus celui de cette direction.
		let groups = DirectionGroups.split(departures.filter { !$0.temporary && $0.destination != nil }) { $0 }
		if groups.isEmpty { return [.init(stop: stop, line: line)] }
		let platforms = groups.map { Set($0.map(\.stopRef)) }
		return groups.enumerated().map { index, group in
			let isShared = platforms.enumerated().contains { $0 != index && !$1.isDisjoint(with: platforms[index]) }
			return .init(
				stop: stop, line: line, platforms: platforms[index].sorted(),
				destinations: Set(group.compactMap(\.destination)).sorted { $0.isOrdered(before: $1) },
				direction: isShared ? group.lazy.compactMap(\.direction).first : nil)
		}
	}
}

private nonisolated extension LineDirection {
	init?(id: String) {
		let parts = id.split(separator: Self.separator, omittingEmptySubsequences: false).map(String.init)
		guard parts.count >= 3, let line = Int(parts[1]) else { return nil }
		self.init(
			stop: parts[0], line: line, platforms: parts[2].isEmpty ? [] : [parts[2]],
			direction: parts.count > 3 ? .init(rawValue: parts[3]) : nil)
	}
}

/// Pas une `EntityStringQuery`, qui saurait chercher par ligne : iOS troquerait la liste à cocher contre un éditeur où les
/// pictogrammes ne sont plus que des carrés unis.
nonisolated struct DirectionQuery: EntityQuery {
	@IntentParameterDependency<DeparturesIntent>(\.$stop) var intent

	/// Comme pour l'arrêt : une ligne qu'on ne sait pas décrire reste choisie.
	func entities(for ids: [String]) async -> [DirectionEntity] {
		let directions = LineDirection.recall(ids)
		let lines = await Line.load(directions.map(\.line))
		let icons = await LinePictures.icons(for: Array(lines.values))
		return directions.map {
			.init(id: $0.id, direction: $0, icon: icons[$0.line])
		}
	}

	func suggestedEntities() async -> [DirectionEntity] {
		guard let stop = intent?.stop.id else { return [] }
		let served = await ServedLine.load(at: stop)
		let directions = await withTaskGroup(of: [LineDirection].self) { group in
			for id in served.map(\.line.id) {
				group.addTask { await LineDirection.load(id, at: stop) }
			}
			return await group.reduce(into: [Int: [LineDirection]]()) { found, directions in
				if let line = directions.first?.line { found[line] = directions }
			}
		}
		LineDirection.remember(directions.values.flatMap(\.self))
		return served.flatMap { served in
			(directions[served.line.id] ?? []).map {
				.init(id: $0.id, direction: $0, network: served.network, icon: served.icon)
			}
		}
	}
}

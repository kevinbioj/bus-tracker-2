import AppIntents

nonisolated struct LineEntity: AppEntity {
	static let typeDisplayRepresentation: TypeDisplayRepresentation = "Ligne"
	static let defaultQuery = LineQuery()

	let id: Int
	let label: String
	/// Seulement à une station que plusieurs réseaux desservent, où deux lignes peuvent porter le même numéro.
	var network: String?
	var icon: Data?

	var displayRepresentation: DisplayRepresentation {
		.init(title: "\(label)", subtitle: network.map { "\($0)" }, image: icon.map { .init(data: $0) })
	}
}

nonisolated struct LineQuery: EntityQuery {
	@IntentParameterDependency<LineDeparturesIntent>(\.$stop) var intent

	/// Comme pour l'arrêt : une ligne qu'on ne sait pas décrire reste choisie.
	func entities(for ids: [Int]) async -> [LineEntity] {
		let known = await Line.load(ids)
		let icons = await LinePictures.icons(for: Array(known.values))
		return ids.map { .init(id: $0, label: known[$0]?.label ?? "Ligne", icon: icons[$0]) }
	}

	func suggestedEntities() async -> [LineEntity] {
		guard let stop = intent?.stop.id else { return [] }
		return await ServedLine.load(at: stop).map {
			.init(id: $0.line.id, label: $0.line.label, network: $0.network, icon: $0.icon)
		}
	}
}

/// Ligne d'une station, telle que la proposent les réglages.
nonisolated struct ServedLine: Sendable {
	let line: Line
	/// Rien si un seul réseau dessert la station.
	let network: String?
	let icon: Data?

	static func load(at ref: String) async -> [ServedLine] {
		guard let stop = await API.fetch(.stops([ref]))?.items.first else { return [] }
		let names = stop.networks.count > 1 ? await NetworkName.load() : [:]
		let icons = await LinePictures.icons(for: stop.networks.flatMap(\.lines))
		return stop.networks.flatMap { network in
			network.lines.map { .init(line: $0, network: names[network.id], icon: icons[$0.id]) }
		}
	}
}

nonisolated extension Line {
	static func load(_ ids: some Sequence<Int>) async -> [Int: Line] {
		await withTaskGroup(of: Line?.self) { group in
			for id in Set(ids) {
				group.addTask { await API.fetchOrRecall(.line(id)) }
			}
			return await group.reduce(into: [:]) { lines, line in if let line { lines[line.id] = line } }
		}
	}
}

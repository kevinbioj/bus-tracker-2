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
	@IntentParameterDependency<DeparturesIntent>(\.$stop) var stopIntent
	@IntentParameterDependency<DeparturesIntent>(\.$stop, \.$platform) var platformIntent
	@IntentParameterDependency<LineDeparturesIntent>(\.$stop) var lineIntent

	/// Comme pour l'arrêt : une ligne qu'on ne sait pas décrire reste choisie.
	func entities(for ids: [Int]) async -> [LineEntity] {
		let known = await Line.load(ids)
		let icons = await LinePictures.icons(for: Array(known.values))
		return ids.map { .init(id: $0, label: known[$0]?.label ?? "Ligne", icon: icons[$0]) }
	}

	func suggestedEntities() async -> [LineEntity] {
		guard let ref = (stopIntent?.stop ?? lineIntent?.stop)?.id, let stop = await API.fetch(.stops([ref]))?.items.first
		else { return [] }
		let names = stop.networks.count > 1 ? await NetworkName.load() : [:]
		let served = await lines(at: platformIntent?.platform, of: ref)
		let networks = stop.networks.map { network in
			(id: network.id, lines: network.lines.filter { served?.contains($0.id) ?? true })
		}
		let icons = await LinePictures.icons(for: networks.flatMap(\.lines))
		return networks.flatMap { network in
			network.lines.map { .init(id: $0.id, label: $0.label, network: names[network.id], icon: icons[$0.id]) }
		}
	}

	/// Rien si aucun quai de cette station n'est choisi.
	private func lines(at platform: PlatformEntity?, of stop: String) async -> Set<Int>? {
		guard let platform, platform.stopRef == stop else { return nil }
		return await Platform.load(at: stop).first { $0.ref == platform.ref }.map { Set($0.services.map(\.line.id)) }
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

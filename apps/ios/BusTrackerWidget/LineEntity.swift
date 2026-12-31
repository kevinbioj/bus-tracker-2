import AppIntents

nonisolated struct LineEntity: AppEntity {
	static let typeDisplayRepresentation: TypeDisplayRepresentation = "Ligne"
	static let defaultQuery = LineQuery()

	let id: Int
	let label: String
	var network: String?
	var icon: Data?

	var displayRepresentation: DisplayRepresentation {
		.init(line: label, network: network, icon: icon)
	}
}

nonisolated extension DisplayRepresentation {
	init(line title: String, network: String?, icon: Data?) {
		self.init(title: "\(title)", subtitle: network.map { "\($0)" }, image: icon.map { .init(data: $0) })
	}
}

nonisolated struct LineQuery: EntityQuery {
	@IntentParameterDependency<LineDeparturesIntent>(\.$stop) var intent

	func entities(for ids: [Int]) async -> [LineEntity] {
		let known = await Line.load(ids, with: API.fetchOrRecall)
		let icons = await LinePictures.icons(for: Array(known.values))
		return ids.map { .init(id: $0, label: known[$0]?.label ?? String(localized: "Ligne"), icon: icons[$0]) }
	}

	func suggestedEntities() async -> [LineEntity] {
		guard let stop = intent?.stop.id else { return [] }
		return await ServedLine.load(at: stop).map {
			.init(id: $0.line.id, label: $0.line.label, network: $0.network, icon: $0.icon)
		}
	}
}

nonisolated struct ServedLine: Sendable {
	let line: Line
	let network: String?
	let icon: Data?

	static func load(at ref: String) async -> [ServedLine] {
		guard let stop = await FoundStops.shared.find(ref) else { return [] }
		let names = stop.networks.count > 1 ? await NetworkNames.shared.load() : [:]
		let icons = await LinePictures.icons(for: stop.lines)
		return stop.lines.map { .init(line: $0, network: $0.networkId.flatMap { names[$0] }, icon: icons[$0.id]) }
	}
}

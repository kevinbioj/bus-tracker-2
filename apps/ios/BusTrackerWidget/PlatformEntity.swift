import AppIntents

/// Un quai de la station choisie, ou tous.
nonisolated struct PlatformEntity: AppEntity {
	static let typeDisplayRepresentation: TypeDisplayRepresentation = "Quai"
	static let defaultQuery = PlatformQuery()
	static let all = PlatformEntity(id: "", title: "Tous les quais")

	private static let separator: Character = "|"

	/// Références de la station et du quai : seule la première dit si le quai est encore celui de l'arrêt choisi.
	let id: String
	let title: String
	var subtitle: String?

	var stopRef: String? { id.split(separator: Self.separator).first.map(String.init) }
	var ref: String? { id.split(separator: Self.separator).last.map(String.init) }

	var displayRepresentation: DisplayRepresentation {
		.init(title: "\(title)", subtitle: subtitle.map { "\($0)" })
	}

	static func id(stop: String, platform: String) -> String { "\(stop)\(separator)\(platform)" }
}

nonisolated struct PlatformQuery: EntityQuery {
	private static let titlesKey = "platform-titles"

	@IntentParameterDependency<DeparturesIntent>(\.$stop) var intent

	/// iOS le demande à chaque rafraîchissement : l'intitulé retenu lors du choix évite d'interroger l'API pour si peu.
	func entities(for ids: [String]) -> [PlatformEntity] {
		let titles = AppGroup.defaults?.dictionary(forKey: Self.titlesKey) as? [String: String] ?? [:]
		return ids.map { $0 == PlatformEntity.all.id ? .all : .init(id: $0, title: titles[$0] ?? "Quai") }
	}

	func suggestedEntities() async -> [PlatformEntity] {
		guard let stop = intent?.stop.id else { return [.all] }
		let platforms = await Platform.load(at: stop)
		// Un arrêt d'un seul quai n'a rien à détailler.
		guard platforms.count > 1 else { return [.all] }
		let entities = platforms.map { platform in
			PlatformEntity(id: PlatformEntity.id(stop: stop, platform: platform.ref), title: platform.title, subtitle: platform.subtitle)
		}
		let titles = AppGroup.defaults?.dictionary(forKey: Self.titlesKey) as? [String: String] ?? [:]
		AppGroup.defaults?.set(
			titles.merging(entities.map { ($0.id, $0.title) }) { _, new in new }, forKey: Self.titlesKey)
		return [.all] + entities
	}

	func defaultResult() -> PlatformEntity? { .all }
}

/// Arrêt physique. La plupart n'ont ni numéro ni nom propre : c'est ce qui y passe qui les distingue.
nonisolated struct Platform: Sendable {
	let ref: String
	/// Souvent celui de la station, que plusieurs quais partagent alors.
	let name: String
	let code: String?
	/// Dans l'ordre du réseau, chacune avec ses destinations des deux prochaines heures.
	let services: [(line: Line, destinations: [String])]

	/// Les lignes sans départ à venir, donc sans direction connue, ferment la marche.
	private var directions: [String] {
		let known = services.filter { !$0.destinations.isEmpty }
			.map { "\($0.line.shortNumber) → \($0.destinations.joined(separator: " / "))" }
		let others = services.filter(\.destinations.isEmpty).map(\.line.shortNumber)
		return others.isEmpty ? known : known + [others.joined(separator: ", ")]
	}

	/// Une direction par ligne, si possible : iOS coupe un sous-titre au-delà de trois.
	var subtitle: String { directions.joined(separator: directions.count <= 3 ? "\n" : ", ") }
	var title: String { code.map { "\(name) – Quai \($0)" } ?? name }

	static func load(at ref: String) async -> [Platform] {
		guard let stop = await API.fetch(.stops([ref]))?.items.first,
			let points = await API.fetch(.platforms(around: stop))?.items.first(where: { $0.ref == ref })?.stopPoints
		else { return [] }
		let destinations = await destinations(at: points.map(\.ref))
		let lines = stop.networks.flatMap(\.lines)
		let ranks = Dictionary(lines.enumerated().map { ($1.id, $0) }) { first, _ in first }

		let platforms = points.map { point in
			let known = destinations[point.ref] ?? [:]
			let served = Set(point.lines.map(\.id)).union(known.keys)
			return Platform(
				ref: point.ref, name: point.name ?? stop.name, code: point.platformCode,
				services: lines.filter { served.contains($0.id) }.map { ($0, known[$0.id] ?? []) })
		}
		func rank(_ platform: Platform) -> Int { platform.services.first.flatMap { ranks[$0.line.id] } ?? .max }
		return platforms
			.filter { !$0.services.isEmpty }
			.sorted { rank($0) == rank($1) ? $0.title.isOrdered(before: $1.title) : rank($0) < rank($1) }
	}

	/// Par quai puis par ligne. Rien ne les donne, sinon les départs eux-mêmes.
	private static func destinations(at refs: [String]) async -> [String: [Int: [String]]] {
		await withTaskGroup(of: (String, [Departure]).self) { group in
			for ref in refs {
				group.addTask { (ref, await API.fetch(.departures(from: ref))?.departures ?? []) }
			}
			return await group.reduce(into: [:]) { result, found in
				let (ref, departures) = found
				for departure in departures {
					guard let line = departure.lineId, let destination = departure.destination,
						result[ref]?[line]?.contains(destination) != true
					else { continue }
					result[ref, default: [:]][line, default: []].append(destination)
				}
			}
		}
	}
}

private nonisolated struct StopMarkers: Decodable, Sendable {
	struct Marker: Decodable, Sendable {
		let ref: String
		@Defaulted var stopPoints: [Point]
	}

	struct Point: Decodable, Sendable {
		struct LineRef: Decodable, Sendable { let id: Int }

		let ref: String
		let name: String?
		let platformCode: String?
		@Defaulted var lines: [LineRef]
	}

	let items: [Marker]
}

private nonisolated extension Endpoint {
	/// Seuls les marqueurs de la carte disent quelles lignes desservent chaque quai.
	static func platforms(around stop: StopResult) -> Endpoint<StopMarkers> {
		let margin = 0.002
		return .init("stops", "markers", query: [
			.init("swLat", stop.latitude - margin), .init("swLon", stop.longitude - margin),
			.init("neLat", stop.latitude + margin), .init("neLon", stop.longitude + margin),
			.init("withStopPoints", true),
		])
	}
}

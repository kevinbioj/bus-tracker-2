import CoreLocation

nonisolated struct StopResult: Decodable, Identifiable, Sendable {
	struct LineDestinations: Decodable, Sendable {
		@Lossy var direction: JourneyDirection?
		fileprivate let destinations: [String]

		var label: String { Terminus.label(of: destinations) }
	}

	struct Service: Identifiable, Sendable {
		let networkId: Int
		let line: Line
		let announced: LineDestinations?

		var id: String { "\(line.id)|\(announced?.direction?.rawValue ?? "")" }
		var destination: String { announced?.label ?? "" }
		var directionRank: Int { announced?.direction?.rank ?? 0 }
	}

	struct ServingNetwork: Decodable, Identifiable, Sendable {
		private enum CodingKeys: CodingKey { case id, lines }

		private struct Announced: Decodable {
			let id: Int
			@Defaulted var directions: [LineDestinations]
		}

		let id: Int
		let lines: [Line]
		fileprivate let directions: [Int: [LineDestinations]]

		init(from decoder: any Decoder) throws {
			let container = try decoder.container(keyedBy: CodingKeys.self)
			id = try container.decode(Int.self, forKey: .id)
			lines = try container.decode([Line].self, forKey: .lines)
			let announced = try container.decode([Announced].self, forKey: .lines)
			directions = Dictionary(announced.map { ($0.id, $0.directions) }) { first, _ in first }
		}
	}

	let ref: String
	let name: String
	let latitude: Double
	let longitude: Double
	let platformCode: String?
	@Defaulted var temporary: Bool
	let networks: [ServingNetwork]

	var id: String { ref }
	var lines: [Line] { networks.flatMap(\.lines).inNetworkOrder() }
	var hasDestinations: Bool { networks.contains { $0.directions.values.contains { !$0.isEmpty } } }

	var services: [Service] {
		networks.flatMap { network in
			network.lines.flatMap { line -> [Service] in
				let directions = network.directions[line.id] ?? []
				let announced = directions.isEmpty ? [nil] : directions.map(Optional.some)
				return announced.map { .init(networkId: network.id, line: line, announced: $0) }
			}
		}
	}
}

nonisolated extension StopResult {
	/// Limite de l'API, par requête.
	private static let maximumRefs = 100

	static func load(
		_ refs: some Sequence<String>, with fetch: @escaping @Sendable (Endpoint<ItemList<StopResult>>) async -> ItemList<StopResult>?
	) async -> [StopResult]? {
		let refs = refs.sorted()
		return await withTaskGroup(of: [StopResult]?.self) { group in
			for start in stride(from: 0, to: refs.count, by: maximumRefs) {
				let batch = Array(refs[start..<min(start + maximumRefs, refs.count)])
				group.addTask { await fetch(.stops(batch))?.items }
			}
			var stops: [StopResult] = []
			for await found in group {
				guard let found else { return nil }
				stops += found
			}
			return stops
		}
	}
}

nonisolated struct StopName: Sendable {
	fileprivate let text: String

	init?(_ query: String) {
		text = query.trimmingCharacters(in: .whitespaces)
		if text.count < 2 { return nil }
	}
}

nonisolated extension Endpoint {
	static func stops(_ refs: [String]) -> Endpoint<ItemList<StopResult>> {
		.init("stops", query: refs.map { URLQueryItem("ref", $0) })
	}

	static func platforms(of station: String) -> Endpoint<ItemList<StopResult>> { .init("stops", station, "platforms") }

	static func stops(named name: StopName, countries: Set<String>, near: CLLocationCoordinate2D?) -> Endpoint<ItemList<StopResult>> {
		var parameters = [URLQueryItem("query", name.text), .init("countryCodes", countries.sorted().joined(separator: ","))]
		if let near { parameters += [.init("latitude", near.latitude), .init("longitude", near.longitude)] }
		return .init("stops", "search", query: parameters)
	}
}

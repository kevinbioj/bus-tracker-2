import Foundation

nonisolated struct MapFilter: Equatable, Sendable {
	/// Limite de l'API et du protocole temps réel, qui coupe la connexion au-delà.
	static let maximumLines = 50

	let networkId: Int
	let lineIds: [Int]?

	init(networkId: Int, lineIds: [Int] = []) {
		self.networkId = networkId
		self.lineIds = lineIds.isEmpty ? nil : lineIds.prefix(Self.maximumLines).sorted()
	}

	init?(_ line: Line) {
		guard let networkId = line.networkId else { return nil }
		self.init(networkId: networkId, lineIds: [line.id])
	}

	var selectsLines: Bool { lineIds != nil }
}

nonisolated extension Endpoint {
	static func markers(_ filter: MapFilter, kinds: Set<PositionKind>) -> Endpoint<ItemList<VehicleMarker>> {
		let sides = Bounds.world.sides.map { URLQueryItem($0, $1) }
		let lines = (filter.lineIds ?? []).map { URLQueryItem("lineId", $0) }
		let network = URLQueryItem("networkId", filter.networkId)
		return .init("vehicle-journeys", "markers", query: sides + [network, .positionTypes(kinds)] + lines)
	}

	/// En erreur si aucun tracé n'est connu.
	static func pathBounds(_ filter: MapFilter) -> Endpoint<Bounds> {
		.init("networks", "\(filter.networkId)", "bounds", query: (filter.lineIds ?? []).map { .init("lineId", $0) })
	}
}

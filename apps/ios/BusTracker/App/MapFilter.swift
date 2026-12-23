import Foundation

nonisolated struct MapFilter: Equatable, Sendable {
	let networkId: Int
	/// Vide : le réseau entier.
	var lineIds: [Int] = []

	var selectsLines: Bool { !lineIds.isEmpty }
}

nonisolated struct VehicleMarkers: Decodable, Sendable {
	let items: [VehicleMarker]
}

nonisolated extension Endpoint {
	static func markers(_ filter: MapFilter) -> Endpoint<VehicleMarkers> {
		let sides = Bounds.world.sides.map { URLQueryItem($0, $1) }
		let lines = filter.lineIds.map { URLQueryItem("lineId", $0) }
		return .init("vehicle-journeys", "markers", query: sides + [.init("networkId", filter.networkId)] + lines)
	}
}

import CoreLocation

nonisolated struct StopPoint: Decodable, Equatable, Sendable, Located {
	struct LineRef: Decodable, Equatable, Sendable {
		let id: Int
		let networkId: Int
	}

	let ref: String
	let name: String?
	let latitude: Double
	let longitude: Double
	let platformCode: String?
	let code: String?
	let mode: VehicleType?
	let wheelchairBoarding: Bool?
	@Defaulted var lines: [LineRef]
}

nonisolated struct StopMarker: Decodable, Equatable, Sendable, Identifiable, Located {
	let ref: String
	let name: String
	let latitude: Double
	let longitude: Double
	let mode: VehicleType
	@Defaulted var stopPoints: [StopPoint]

	var id: String { ref }
}

nonisolated enum BoardDirection: String, Codable, Sendable { case departures, arrivals }

nonisolated struct BoardKey: Hashable, Encodable, Sendable {
	let ref: String
	let direction: BoardDirection
}

nonisolated struct StopBoard: Decodable, Equatable, Sendable {
	struct Stop: Decodable, Equatable, Sendable, Located {
		let ref: String
		let name: String
		let latitude: Double
		let longitude: Double
		let mode: VehicleType
		let networkIds: [Int]
		/// Vrai si la station publie aussi ses arrivées.
		let arrivals: Bool
		let stopPoints: [StopPoint]
	}

	let stop: Stop
	private let stopPointRef: String?
	let departures: [Departure]

	/// Le quai demandé, ou rien si le tableau est celui de toute la station.
	var stopPoint: StopPoint? { stop.stopPoints.first { $0.ref == stopPointRef } }
	var name: String { stopPoint?.name ?? stop.name }
	var coordinate: CLLocationCoordinate2D { stopPoint?.coordinate ?? stop.coordinate }

	/// Ceux de tous les quais décrits : à une station, chacun a souvent le sien.
	var codes: [String] {
		Set((stopPoint.map { [$0] } ?? stop.stopPoints).compactMap(\.code)).sorted { $0.isOrdered(before: $1) }
	}

	func shared<Value: Hashable>(_ value: (StopPoint) -> Value?) -> Value? {
		let values = Set((stopPoint.map { [$0] } ?? stop.stopPoints).map(value))
		return values.count == 1 ? values.first ?? nil : nil
	}
}

extension AppModel {
	func boardKey(for ref: String) -> BoardKey { .init(ref: ref, direction: boardDirections[ref] ?? .departures) }

	/// L'arrêt est le même dans les deux sens : à défaut du tableau demandé, l'autre le décrit aussi bien.
	func board(_ ref: String) -> StopBoard? {
		let key = boardKey(for: ref)
		let other = BoardKey(ref: ref, direction: key.direction == .departures ? .arrivals : .departures)
		return live.boards[key]?.value ?? live.boards[other]?.value
	}
}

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

	/// Une station n'est publiée que sous son réseau principal, alors que chaque course désigne ses arrêts sous le sien : seul
	/// l'identifiant les rapproche.
	static func localId(of ref: String) -> Substring { ref.firstRange(of: ":StopPoint:").map { ref[$0.upperBound...] } ?? ref[...] }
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
		let code: String?
		let latitude: Double
		let longitude: Double
		let mode: VehicleType
		let networkIds: [Int]
		let arrivals: Bool
		let stopPoints: [StopPoint]
	}

	let stop: Stop
	private let stopPointRef: String?
	let departures: [Departure]

	var stopPoint: StopPoint? { stop.stopPoints.first { $0.ref == stopPointRef } }
	var name: String { stopPoint?.name ?? stop.name }
	var coordinate: CLLocationCoordinate2D { stopPoint?.coordinate ?? stop.coordinate }

	var code: String? { stopPoint.map(\.code) ?? stop.code }

	var wheelchairBoarding: Bool? {
		let values = Set((stopPoint.map { [$0] } ?? stop.stopPoints).map(\.wheelchairBoarding))
		return values.count == 1 ? values.first ?? nil : nil
	}
}

/// Station ou quai : seul son tableau, une fois reçu, le dit.
struct ConsultedStop {
	let ref: String
	let board: StopBoard?

	var stationRef: String { board?.stop.ref ?? ref }

	func isStation(_ stop: StopMarker) -> Bool { stationRef == stop.ref }

	func includes(_ point: StopPoint, of stop: StopMarker) -> Bool {
		point.ref == ref || (board?.stopPoint.map { $0.ref == point.ref } ?? isStation(stop))
	}

	func isServed(by call: Call) -> Bool { StopPoint.localId(of: ref) == StopPoint.localId(of: call.stopRef) }
}

extension AppModel {
	var consultedStop: ConsultedStop? { sheet.stopRef.map { .init(ref: $0, board: board($0)) } }

	func boardKey(for ref: String) -> BoardKey { .init(ref: ref, direction: boardDirections[ref] ?? .departures) }

	func board(_ ref: String) -> StopBoard? {
		let key = boardKey(for: ref)
		let other = BoardKey(ref: ref, direction: key.direction == .departures ? .arrivals : .departures)
		return live.boards[key]?.value ?? live.boards[other]?.value
	}
}

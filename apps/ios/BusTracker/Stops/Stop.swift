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

nonisolated struct Departure: Decodable, Equatable, Sendable {
	let stopName: String
	let platformName: String?
	let lineId: Int?
	let lineNetworkId: Int?
	let destination: String?
	let originName: String?
	let missionCode: String?
	let journeyNumber: String?
	let wheelchairAccessible: Bool?
	let aimedTime: Timestamp
	let expectedTime: Timestamp?
	let callStatus: CallStatus
	@Defaulted var canceled: Bool
	@Defaulted var potentiallyCanceled: Bool
	@Defaulted var temporary: Bool
	@Defaulted var relocated: Bool
	@Lossy var onDemand: OnDemand?
	@Defaulted var realtime: Bool
	private let tracked: Bool
	private let journeyId: String?
	let vehicleNumber: String?
	let voitureNumber: String?
	// Départs à proximité seulement.
	let stopAreaName: String?
	let distance: Double?

	var trackedJourneyId: String? { tracked ? journeyId : nil }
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

	func shared<Value: Hashable>(_ value: (StopPoint) -> Value?) -> Value? {
		let values = Set((stopPoint.map { [$0] } ?? stop.stopPoints).map(value))
		return values.count == 1 ? values.first ?? nil : nil
	}
}

nonisolated struct NearbyDepartures: Decodable, Sendable {
	let departures: [Departure]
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

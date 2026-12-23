import CoreLocation

nonisolated struct StopPoint: Decodable, Equatable, Sendable {
	struct LineRef: Decodable, Equatable, Sendable {
		let id: Int
		let networkId: Int
	}

	let ref: String
	let name: String?
	fileprivate let latitude: Double
	fileprivate let longitude: Double
	let platformCode: String?
	let code: String?
	let mode: VehicleType?
	let wheelchairBoarding: Bool?
	@Defaulted var lines: [LineRef]

	var coordinate: CLLocationCoordinate2D { .init(latitude: latitude, longitude: longitude) }
}

nonisolated struct StopMarker: Decodable, Equatable, Sendable, Identifiable {
	let ref: String
	let name: String
	private let latitude: Double
	private let longitude: Double
	let mode: VehicleType
	@Defaulted var stopPoints: [StopPoint]

	var id: String { ref }
	var coordinate: CLLocationCoordinate2D { .init(latitude: latitude, longitude: longitude) }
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
	let onDemand: String?
	@Defaulted var realtime: Bool
	private let tracked: Bool
	private let journeyId: String?
	let vehicleNumber: String?
	let voitureNumber: String?
	// Départs à proximité seulement.
	let stopAreaName: String?
	let distance: Double?

	/// Course à retrouver sur la carte, quand son véhicule est suivi.
	var trackedJourneyId: String? { tracked ? journeyId : nil }
}

nonisolated struct StopBoard: Decodable, Equatable, Sendable {
	struct Stop: Decodable, Equatable, Sendable {
		let ref: String
		let name: String
		fileprivate let latitude: Double
		fileprivate let longitude: Double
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
	var coordinate: CLLocationCoordinate2D {
		stopPoint?.coordinate ?? .init(latitude: stop.latitude, longitude: stop.longitude)
	}

	/// Ce que ses quais ont en commun, ou rien s'ils diffèrent.
	func shared<Value: Hashable>(_ value: (StopPoint) -> Value?) -> Value? {
		let values = Set((stopPoint.map { [$0] } ?? stop.stopPoints).map(value))
		return values.count == 1 ? values.first ?? nil : nil
	}
}

nonisolated struct NearbyDepartures: Decodable, Sendable {
	let departures: [Departure]
}

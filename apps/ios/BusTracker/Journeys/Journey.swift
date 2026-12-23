import CoreLocation

nonisolated enum CallStatus: String, OpenEnum, Sendable {
	case scheduled = "SCHEDULED", unscheduled = "UNSCHEDULED", skipped = "SKIPPED"
	static let unknown = scheduled
}

nonisolated struct Call: Decodable, Equatable, Sendable {
	struct Time {
		let aimed: Timestamp
		let expected: Timestamp?

		var best: Timestamp { expected ?? aimed }
	}

	private let aimedTime: Timestamp
	private let expectedTime: Timestamp?
	private let aimedArrivalTime: Timestamp?
	private let expectedArrivalTime: Timestamp?
	let stopRef: String
	let stopName: String
	let stopOrder: Int
	private let latitude: Double?
	private let longitude: Double?
	let platformName: String?
	let distanceTraveled: Double?
	fileprivate let callStatus: CallStatus
	@Defaulted var flags: [String]

	var departure: Time { .init(aimed: aimedTime, expected: expectedTime) }

	/// Publiée seulement si elle diffère du départ ; elle ne se compare qu'à un départ de même nature,
	/// théorique ou temps réel.
	var arrival: Time? {
		guard let aimedArrivalTime, (expectedArrivalTime == nil) == (expectedTime == nil) else { return nil }
		let arrival = Time(aimed: aimedArrivalTime, expected: expectedArrivalTime)
		return arrival.best.date <= departure.best.date ? arrival : nil
	}

	var coordinate: CLLocationCoordinate2D? {
		guard let latitude, let longitude else { return nil }
		return .init(latitude: latitude, longitude: longitude)
	}
}

nonisolated enum PositionSource: String, OpenEnum, Sendable {
	case gps = "GPS", computed = "COMPUTED"
	static let unknown = computed
}

nonisolated struct Journey: Decodable, Equatable, Sendable {
	struct Position: Decodable, Equatable, Sendable {
		private let latitude: Double
		private let longitude: Double
		fileprivate let type: PositionSource
		let distanceTraveled: Double?
		let recordedAt: Timestamp

		var coordinate: CLLocationCoordinate2D { .init(latitude: latitude, longitude: longitude) }
	}

	struct Vehicle: Decodable, Equatable, Sendable {
		let id: Int?
		let number: String
		let type: VehicleType?
		let designation: String?
		let airConditioning: String?
	}

	enum CallKind: Hashable { case regular, skipped, extra }

	let id: String
	let lineId: Int?
	let networkId: Int
	private let destination: String?
	@Defaulted var calls: [Call]
	let position: Position
	let occupancy: String?
	let pathRef: String?
	@Defaulted var isAdded: Bool
	let vehicle: Vehicle?
	let missionCode: String?
	let voitureNumber: String?
	let wheelchairAccessible: Bool?
	let bikesAllowed: Bool?
	private let girouette: Lossy<Girouette>?

	var headsign: String { destination ?? calls.last?.stopName ?? "Destination inconnue" }

	/// Même règle que `getVehicleJourneyPositionType` dans `libraries/contracts`.
	var positionKind: PositionKind {
		if position.type == .gps { return .gps }
		return isAdded || calls.contains { $0.callStatus != .unscheduled && $0.departure.expected != nil } ? .estimated : .scheduled
	}

	/// Une course ajoutée n'a que des arrêts hors horaire : aucun n'y est supplémentaire.
	func kind(of call: Call) -> CallKind {
		switch call.callStatus {
		case .skipped: .skipped
		case .unscheduled where !isAdded: .extra
		case .scheduled, .unscheduled: .regular
		}
	}

	func girouette(line: Line?) -> Girouette { girouette?.value ?? .automatic(line: line, destination: headsign) }
}

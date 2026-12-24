import CoreLocation

nonisolated enum CallStatus: String, OpenEnum, Sendable {
	case scheduled = "SCHEDULED", unscheduled = "UNSCHEDULED", skipped = "SKIPPED"
	static let unknown = scheduled
}

nonisolated enum OnDemand: String, Decodable, Sendable {
	case phone = "PHONE", driver = "DRIVER"

	var symbol: String { self == .phone ? "phone.fill" : "hand.raised.fill" }
	var label: String { self == .phone ? "Montée sur réservation" : "Montée sur signe au conducteur" }
}

nonisolated enum CallFlag: String, OpenEnum, Sendable {
	case noPickup = "NO_PICKUP", noDropOff = "NO_DROP_OFF", phonePickup = "PHONE_PICKUP", driverPickup = "DRIVER_PICKUP"
	case unknown = "UNKNOWN"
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
	@Defaulted private var flags: [CallFlag]

	var departure: Time { .init(aimed: aimedTime, expected: expectedTime) }

	/// Publiée seulement si elle diffère du départ ; elle ne se compare qu'à un départ de même nature,
	/// théorique ou temps réel.
	var arrival: Time? {
		guard let aimedArrivalTime, (expectedArrivalTime == nil) == (expectedTime == nil) else { return nil }
		let arrival = Time(aimed: aimedArrivalTime, expected: expectedArrivalTime)
		return arrival.best.date <= departure.best.date ? arrival : nil
	}

	/// Même règle que `getCallOnDemand` dans `libraries/contracts`.
	var onDemand: OnDemand? { flags.contains(.phonePickup) ? .phone : flags.contains(.driverPickup) ? .driver : nil }
	var isPickupOnly: Bool { flags.contains(.noDropOff) && !flags.contains(.noPickup) }
	var isDropOffOnly: Bool { flags.contains(.noPickup) && !flags.contains(.noDropOff) }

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
	struct Position: Decodable, Equatable, Sendable, Located {
		let latitude: Double
		let longitude: Double
		fileprivate let type: PositionSource
		let distanceTraveled: Double?
		let recordedAt: Timestamp
	}

	enum AirConditioning: String, Decodable, Sendable {
		case present = "PRESENT", outOfService = "OUT_OF_SERVICE", absent = "ABSENT"
	}

	enum Occupancy: String, Decodable, Sendable {
		case low = "LOW", medium = "MEDIUM", high = "HIGH", noPassengers = "NO_PASSENGERS"
	}

	struct Vehicle: Decodable, Equatable, Sendable {
		let id: Int?
		let number: String
		let type: VehicleType?
		let designation: String?
		@Lossy var airConditioning: AirConditioning?
	}

	enum CallKind: Hashable { case regular, skipped, extra }

	let id: String
	let lineId: Int?
	let networkId: Int
	private let destination: String?
	@Defaulted var calls: [Call]
	let position: Position
	@Lossy var occupancy: Occupancy?
	let pathRef: String?
	@Defaulted var isAdded: Bool
	let vehicle: Vehicle?
	let missionCode: String?
	let voitureNumber: String?
	let wheelchairAccessible: Bool?
	let bikesAllowed: Bool?
	@Lossy private var girouette: Girouette?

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

	func girouette(line: Line?) -> Girouette { girouette ?? .automatic(line: line, destination: headsign) }
}

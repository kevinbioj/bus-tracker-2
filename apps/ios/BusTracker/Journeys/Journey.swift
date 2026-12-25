import CoreLocation

nonisolated enum PositionSource: String, OpenEnum, Sendable {
	case gps = "GPS", computed = "COMPUTED"
	static let unknown = computed
}

nonisolated struct Journey: Decodable, Equatable, Sendable {
	struct Position: Decodable, Equatable, Sendable, Located {
		let latitude: Double
		let longitude: Double
		/// Cap, en degrés depuis le nord.
		let bearing: Double?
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

	func girouette(line: Line?) -> Girouette { girouette ?? .automatic(line: line, destination: headsign) }
}

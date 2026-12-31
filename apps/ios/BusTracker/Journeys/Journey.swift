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

	struct Vehicle: Decodable, Equatable, Sendable, Identifiable {
		let id: Int?
		let number: String
		let type: VehicleType?
		let designation: String?
		@Lossy var airConditioning: AirConditioning?
		let usbPorts: Bool?

		func title(on line: Line?) -> String { VehicleType?.known(type, orOfLine: line?.type).title(number: number) }
	}

	let lineId: Int?
	let networkId: Int
	private let destination: String?
	/// Seulement les arrêts à venir.
	@Defaulted var calls: [Call]
	/// Arrêts déjà desservis dont le serveur sait plus que l'horaire théorique, à la dernière heure qui en était annoncée.
	@Defaulted private var passedCalls: [Call]
	private let journeyRef: String?
	private let serviceDate: String?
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

	var headsign: String { destination ?? calls.last?.stopName ?? String(localized: "Destination inconnue") }

	var date: JourneyDate? { isAdded ? nil : .init(journeyRef, on: serviceDate) }

	func servedCalls(scheduled: [Call]) -> [Call] {
		(scheduled.isEmpty ? passedCalls : pastCalls(scheduled: scheduled)).filter { $0.callStatus != .skipped }
	}

	/// Rien tant que l'horaire théorique manque, pour ne pas montrer une desserte à trous ; une course ajoutée n'en a pas.
	func pastCalls(scheduled: [Call]) -> [Call] {
		guard let next = calls.first?.stopOrder, isAdded || !scheduled.isEmpty else { return [] }
		let known = Set(passedCalls.map(\.stopOrder))
		return (passedCalls + scheduled.filter { !known.contains($0.stopOrder) })
			.filter { $0.stopOrder < next }
			.sorted { $0.stopOrder < $1.stopOrder }
	}

	/// Même règle que `getVehicleJourneyPositionType` dans `libraries/contracts`.
	var positionKind: PositionKind {
		if position.type == .gps { return .gps }
		return isAdded || calls.contains { $0.callStatus != .unscheduled && $0.departure.expected != nil } ? .estimated : .scheduled
	}

	func girouette(line: Line?) -> Girouette { girouette ?? .automatic(line: line, destination: headsign) }
}

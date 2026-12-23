import CoreLocation

nonisolated struct Vehicle: Decodable, Equatable, Sendable, Identifiable {
	struct Activity: Decodable, Equatable, Sendable {
		struct Position: Decodable, Equatable, Sendable {
			private let latitude: Double
			private let longitude: Double

			var coordinate: CLLocationCoordinate2D { .init(latitude: latitude, longitude: longitude) }
		}

		fileprivate let status: String
		let since: Timestamp?
		let lineId: Int?
		/// Course à retrouver sur la carte.
		let markerId: String?
		let position: Position?
	}

	let id: Int
	let networkId: Int
	let `operator`: Operator?
	let operatorId: Int?
	let number: String
	let type: VehicleType
	let designation: String?
	let tcId: Int?
	let archivedAt: Timestamp?
	let activity: Activity
	@Defaulted var activeMonths: [String]

	var isOnline: Bool { activity.status == "online" }
	var isArchived: Bool { archivedAt != nil }

	var title: String { Self.title(number: number, isTrain: type == .rail) }

	static func title(number: String, isTrain: Bool) -> String { isTrain ? "Train \(number)" : "Véhicule n°\(number)" }

	func archivedLabel(in timeZone: TimeZone) -> String? {
		archivedAt.map { "Archivé le \($0.date.formatted(Date.dayPattern, in: timeZone))" }
	}

	func isNumbered(before other: Vehicle) -> Bool { number.localizedStandardCompare(other.number) == .orderedAscending }
}

nonisolated struct LineActivity: Decodable, Hashable, Sendable {
	let lineId: Int
	let startedAt: Timestamp
	let updatedAt: Timestamp

	/// Le serveur ne clôt pas une activité : elle l'est quand elle cesse d'être mise à jour.
	var isOngoing: Bool { updatedAt.date.timeIntervalSinceNow > -600 }
}

nonisolated struct VehicleTimeline: Decodable, Sendable {
	struct Day: Decodable, Sendable, Identifiable {
		let date: String
		let activities: [LineActivity]
		var id: String { date }
	}

	let timeline: [Day]
}

nonisolated struct JourneyActivity: Decodable, Sendable, Identifiable {
	struct Endpoint: Decodable, Sendable {
		let name: String?
		let aimedTime: Timestamp?
	}

	struct ObservedCall: Decodable, Sendable {
		let order: Int
		let stopName: String
		let callStatus: CallStatus
		let aimedTime: Timestamp
		let realTime: Timestamp?
	}

	let id: Int
	let lineId: Int
	let direction: String?
	let voitureNumber: String?
	let origin: Endpoint
	let terminus: Endpoint
	let startedAt: Timestamp
	let updatedAt: Timestamp
	let ongoing: Bool
	@Defaulted var hasCalls: Bool
	@Defaulted var calls: [ObservedCall]
}

nonisolated struct VehicleDay: Decodable, Sendable {
	let date: String
	let activeDays: [String]
	let journeys: [JourneyActivity]
	let lineActivities: [LineActivity]
}

nonisolated struct LineAssignments: Decodable, Sendable {
	struct Assignment: Decodable, Sendable, Identifiable {
		struct Range: Decodable, Sendable {
			let startedAt: Timestamp
			let endedAt: Timestamp?
		}

		let id: Int
		let number: String
		let designation: String?
		let activities: [Range]
	}

	let activeDays: [String]
	private(set) var vehicles: [Assignment]

	/// Par numéro de parc croissant.
	var sorted: LineAssignments {
		var copy = self
		copy.vehicles.sort { $0.number.localizedStandardCompare($1.number) == .orderedAscending }
		return copy
	}
}

nonisolated struct NetworkNote: Decodable, Sendable, Identifiable {
	let id: Int
	let title: String
	let content: String?
}

nonisolated extension Endpoint {
	static func vehicle(_ id: Int) -> Endpoint<Vehicle> { .init("vehicles", "\(id)") }

	static func vehicles(ofNetwork id: Int) -> Endpoint<[Vehicle]> { .init("vehicles", query: [.init("networkId", id)]) }

	/// Sans date, le dernier jour d'activité du véhicule.
	static func day(ofVehicle id: Int, date: String?) -> Endpoint<VehicleDay> {
		.init("vehicles", "\(id)", "day", query: date.map { [.init("date", $0)] } ?? [])
	}

	static func activities(ofVehicle id: Int, month: String) -> Endpoint<VehicleTimeline> {
		.init("vehicles", "\(id)", "activities", query: [.init("month", month)])
	}

	static func journeyActivity(_ id: Int) -> Endpoint<JourneyActivity> { .init("journey-activities", "\(id)") }

	static func assignments(ofLine id: Int, date: String) -> Endpoint<LineAssignments> {
		.init("lines", "\(id)", "vehicle-assignments", query: [.init("date", date)])
	}

	static func notes(ofNetwork id: Int) -> Endpoint<[NetworkNote]> { .init("networks", "\(id)", "notes") }
}

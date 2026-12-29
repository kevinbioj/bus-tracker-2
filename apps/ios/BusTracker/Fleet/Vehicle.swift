import Foundation

enum Fleet {
	static let refreshInterval = 20.0
}

nonisolated struct Vehicle: Decodable, Equatable, Sendable, Identifiable {
	struct Activity: Decodable, Equatable, Sendable {
		struct Position: Decodable, Equatable, Sendable, Located {
			let latitude: Double
			let longitude: Double
		}

		fileprivate let status: String
		let since: Timestamp?
		let lineId: Int?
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

	/// Un véhicule que son réseau ne type pas, comme ceux de la SNCF, est du type de sa ligne.
	static func title(number: String, type: VehicleType?, line: Line?) -> String {
		switch [type, line?.type].compactMap(\.self).first(where: { $0 != .unknown }) {
		case .rail: String(localized: "Train \(number)")
		case let type?: String(localized: "\(type.label) n°\(number)")
		case nil: String(localized: "Véhicule n°\(number)")
		}
	}

	func archivedLabel(in timeZone: TimeZone) -> String? {
		archivedAt.map { String(localized: "Archivé le \($0.date.formatted(Date.dayPattern, in: timeZone))") }
	}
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
	@Lossy var direction: JourneyDirection?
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

	var sorted: LineAssignments {
		var copy = self
		copy.vehicles.sort { $0.number.isOrdered(before: $1.number) }
		return copy
	}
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
}

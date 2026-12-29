nonisolated enum CallStatus: String, OpenEnum, Sendable {
	case scheduled = "SCHEDULED", unscheduled = "UNSCHEDULED", skipped = "SKIPPED"
	static let unknown = scheduled
}

nonisolated enum OnDemand: String, Decodable, Sendable {
	case phone = "PHONE", driver = "DRIVER"

	var symbol: String { self == .phone ? "phone.fill" : "hand.raised.fill" }
	var label: String { self == .phone ? String(localized: "Montée sur réservation") : String(localized: "Montée sur signe au conducteur") }
}

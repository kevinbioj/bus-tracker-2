/// Sens d'une course : le 0 puis le 1 du GTFS.
nonisolated enum JourneyDirection: String, Codable, Sendable {
	case outbound = "OUTBOUND"
	case inbound = "INBOUND"

	var rank: Int { self == .outbound ? 0 : 1 }
	var label: String { self == .outbound ? String(localized: "Aller") : String(localized: "Retour") }
}

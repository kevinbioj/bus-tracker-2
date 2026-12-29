nonisolated enum VehicleType: String, OpenEnum, CaseIterable, Sendable {
	case tramway = "TRAMWAY", subway = "SUBWAY", rail = "RAIL", trolley = "TROLLEY", funicular = "FUNICULAR"
	case gondola = "GONDOLA", bus = "BUS", ferry = "FERRY", coach = "COACH", unknown = "UNKNOWN"

	var label: String {
		switch self {
		case .tramway: String(localized: "Tramway")
		case .subway: String(localized: "Métro")
		case .rail: String(localized: "Train")
		case .trolley: String(localized: "Trolleybus")
		case .funicular: String(localized: "Funiculaire")
		case .gondola: String(localized: "Télécabine")
		case .bus: String(localized: "Bus")
		case .ferry: String(localized: "Ferry")
		case .coach: String(localized: "Car")
		case .unknown: String(localized: "Autre")
		}
	}

	var symbol: String {
		switch self {
		case .tramway: "tram.fill"
		case .subway: "tram.fill.tunnel"
		case .rail: "train.side.front.car"
		case .trolley: "bus.doubledecker.fill"
		case .funicular: "cablecar"
		case .gondola: "cablecar.fill"
		case .ferry: "ferry.fill"
		case .bus, .coach, .unknown: "bus.fill"
		}
	}
}

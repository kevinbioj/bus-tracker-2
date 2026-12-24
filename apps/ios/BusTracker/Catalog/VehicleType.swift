nonisolated enum VehicleType: String, OpenEnum, CaseIterable, Sendable {
	case tramway = "TRAMWAY", subway = "SUBWAY", rail = "RAIL", trolley = "TROLLEY", funicular = "FUNICULAR"
	case gondola = "GONDOLA", bus = "BUS", ferry = "FERRY", coach = "COACH", unknown = "UNKNOWN"

	var label: String {
		switch self {
		case .tramway: "Tramway"
		case .subway: "Métro"
		case .rail: "Train"
		case .trolley: "Trolleybus"
		case .funicular: "Funiculaire"
		case .gondola: "Télécabine"
		case .bus: "Bus"
		case .ferry: "Ferry"
		case .coach: "Car"
		case .unknown: "Autre"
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

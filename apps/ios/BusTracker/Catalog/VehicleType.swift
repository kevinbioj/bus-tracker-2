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

nonisolated extension VehicleType? {
	/// Un véhicule que son réseau ne type pas, comme ceux de la SNCF, est du type de sa ligne.
	static func known(_ type: VehicleType?, orOfLine lineType: VehicleType?) -> VehicleType? {
		[type, lineType].compactMap(\.self).first { $0 != .unknown }
	}

	func title(number: String) -> String {
		switch self {
		case .rail: String(localized: "Train \(number)")
		case let type?: String(localized: "\(type.label) n°\(number)")
		case nil: String(localized: "Véhicule n°\(number)")
		}
	}

	var dwellPlace: String {
		switch self {
		case .rail, .subway: String(localized: "À quai (train)", defaultValue: "À quai")
		case .ferry: String(localized: "À quai (bateau)", defaultValue: "À quai")
		case .tramway, .funicular: String(localized: "À quai")
		case .bus, .trolley, .coach, .gondola, .unknown, nil: String(localized: "À l'arrêt")
		}
	}
}

import CoreLocation

nonisolated enum CallFlag: String, OpenEnum, Sendable {
	case noPickup = "NO_PICKUP", noDropOff = "NO_DROP_OFF", phonePickup = "PHONE_PICKUP", driverPickup = "DRIVER_PICKUP"
	case unknown = "UNKNOWN"
}

nonisolated enum CallKind: Hashable, Sendable { case regular, skipped, extra }

nonisolated struct Call: Decodable, Equatable, Sendable {
	struct Time {
		let aimed: Timestamp
		let expected: Timestamp?

		var best: Timestamp { expected ?? aimed }
	}

	private let aimedTime: Timestamp
	private var expectedTime: Timestamp?
	private let aimedArrivalTime: Timestamp?
	private var expectedArrivalTime: Timestamp?
	let stopRef: String
	let stopName: String
	/// Code destiné aux voyageurs, si le réseau en publie.
	let stopCode: String?
	let stopOrder: Int
	private let latitude: Double?
	private let longitude: Double?
	let platformName: String?
	let distanceTraveled: Double?
	private(set) var callStatus: CallStatus
	@Defaulted private var flags: [CallFlag]

	/// Au dernier arrêt, qui n'a pas de départ, c'est l'heure d'arrivée.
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

	/// L'horaire théorique y prévoit un arrêt : l'heure d'arrivée y compte autant que celle de départ. Une arrivée qui n'en
	/// diffère qu'en temps réel, elle, n'est qu'une avance à résorber.
	var hasPlannedDwell: Bool { aimedArrivalTime.map { $0.date != aimedTime.date } ?? false }

	func delayed(by seconds: TimeInterval) -> Call {
		var call = self
		call.expectedTime = aimedTime.advanced(by: seconds)
		call.expectedArrivalTime = aimedArrivalTime?.advanced(by: seconds)
		return call
	}

	/// Un flux oublie souvent un arrêt sitôt desservi : son heure réelle, une fois passée, reste acquise.
	func recalling(_ known: Call?) -> Call {
		guard expectedTime == nil, let time = known?.expectedTime, time.date <= .now else { return self }
		var call = self
		call.expectedTime = time
		return call
	}

	var skipped: Call {
		var call = self
		call.callStatus = .skipped
		return call
	}

	/// Vrai si, pour se rendre à cet arrêt, un véhicule a déjà quitté le terminus. Le rang seul ne le dit pas, il commence à 0
	/// ou à 1 selon les sources : la distance depuis le départ, en mètres, tranche quand elle est connue.
	func isBeyondOrigin(at distance: Double?) -> Bool { stopOrder > 0 && (distance.map { $0 > 60 } ?? (stopOrder > 1)) }

	/// Une course ajoutée n'a que des arrêts hors horaire : aucun n'y est supplémentaire.
	func kind(isAdded: Bool) -> CallKind {
		switch callStatus {
		case .skipped: .skipped
		case .unscheduled where !isAdded: .extra
		case .scheduled, .unscheduled: .regular
		}
	}
}

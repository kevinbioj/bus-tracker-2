/// Ce que l'app attend du serveur à un instant donné. `RealtimeClient` ne lui envoie que ce qui change.
nonisolated struct Subscriptions: Equatable, Sendable {
	struct Markers: Equatable, Sendable {
		var bounds: Bounds
		var networkIds: [Int]?
		var lineIds: [Int]?
		var positionTypes: [PositionKind]?
		var countryCodes: [String]?
		/// Course à garder même si le filtre l'écarte.
		var includeMarker: String?
	}

	struct Stops: Equatable, Sendable {
		var bounds: Bounds
		var networkIds: [Int]?
		var lineIds: [Int]?
		var withStopPoints: Bool
	}

	struct Position: Equatable, Encodable, Sendable {
		let latitude: Double
		let longitude: Double
	}

	var markers: Markers?
	var stops: Stops?
	var journeyId: String?
	var stop: BoardKey?
	var nearby: Position?
}

/// Messages de `realtimeClientMessageSchema`, dans `libraries/contracts/src/realtime.ts`.
nonisolated enum ClientMessage: Encodable {
	case subscribeMarkers(Subscriptions.Markers, seq: Int)
	case subscribeStops(Subscriptions.Stops?, seq: Int)
	case watchJourney(String?)
	case watchStop(BoardKey?)
	case watchNearby(Subscriptions.Position?)

	private struct Key: CodingKey, ExpressibleByStringLiteral {
		let stringValue: String
		var intValue: Int? { nil }

		init(stringLiteral value: String) { stringValue = value }
		init(stringValue: String) { self.stringValue = stringValue }
		init?(intValue _: Int) { nil }
	}

	/// Le schéma attend `null`, et non un champ absent, pour se désabonner.
	func encode(to encoder: any Encoder) throws {
		var message = encoder.container(keyedBy: Key.self)
		switch self {
		case .subscribeMarkers(let markers, let seq):
			try message.encode("subscribe-markers", forKey: "type")
			try message.encode(seq, forKey: "seq")
			try Self.encode(markers.bounds, in: &message)
			try message.encodeIfPresent(markers.networkIds, forKey: "networkIds")
			try message.encodeIfPresent(markers.lineIds, forKey: "lineIds")
			try message.encodeIfPresent(markers.positionTypes, forKey: "positionTypes")
			try message.encodeIfPresent(markers.countryCodes, forKey: "countryCodes")
			try message.encodeIfPresent(markers.includeMarker, forKey: "includeMarker")
		case .subscribeStops(let stops, let seq):
			try message.encode("subscribe-stops", forKey: "type")
			try message.encode(seq, forKey: "seq")
			guard let stops else { return try message.encodeNil(forKey: "subscription") }
			var subscription = message.nestedContainer(keyedBy: Key.self, forKey: "subscription")
			try Self.encode(stops.bounds, in: &subscription)
			try subscription.encodeIfPresent(stops.networkIds, forKey: "networkIds")
			try subscription.encodeIfPresent(stops.lineIds, forKey: "lineIds")
			try subscription.encode(stops.withStopPoints, forKey: "withStopPoints")
		case .watchJourney(let id):
			try message.encode("watch-journey", forKey: "type")
			try message.encode(id, forKey: "id")
		case .watchStop(let stop):
			try message.encode("watch-stop", forKey: "type")
			try message.encode(stop, forKey: "stop")
		case .watchNearby(let position):
			try message.encode("watch-nearby", forKey: "type")
			try message.encode(position, forKey: "position")
		}
	}

	private static func encode(_ bounds: Bounds, in container: inout KeyedEncodingContainer<Key>) throws {
		for (side, value) in bounds.sides { try container.encode(value, forKey: Key(stringValue: side)) }
	}
}

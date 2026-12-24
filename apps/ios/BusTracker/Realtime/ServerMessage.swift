/// `RealtimeServerMessage`, dans `libraries/contracts/src/realtime.ts`.
nonisolated enum ServerMessage: Decodable, Sendable {
	case hello(version: Int)
	case update(Update)

	struct Update: Decodable, Sendable {
		var markers: Changes<VehicleMarker>?
		var stops: Changes<StopMarker>?
		let journey: JourneyUpdate?
		let journeyAlerts: JourneyAlerts?
		let journeyPaths: JourneyPaths?
		@Defaulted var lines: [LineUpdate]
		@Defaulted var linePaths: [LinePath]
		@Defaulted var lineAlerts: [LineAlerts]
		let stopDepartures: StopDepartures?
		let stopAlerts: StopAlerts?
		let nearbyDepartures: Nearby?
	}

	struct JourneyUpdate: Decodable, Sendable {
		let id: String
		let details: Journey?
	}

	struct JourneyAlerts: Decodable, Sendable {
		let journeyId: String
		let items: [ServiceAlert]
	}

	struct JourneyPaths: Decodable, Sendable {
		let journeyId: String
		let pathRef: String
		let paths: EncodedJourneyPaths?
	}

	struct LineUpdate: Decodable, Sendable {
		let line: Line?
	}

	struct LinePath: Decodable, Sendable {
		let lineId: Int
		let path: EncodedLinePath?
	}

	struct LineAlerts: Decodable, Sendable {
		let lineId: Int
		let items: [ServiceAlert]
	}

	struct StopDepartures: Decodable, Sendable {
		let ref: String
		let direction: BoardDirection
		let departures: StopBoard?
	}

	struct StopAlerts: Decodable, Sendable {
		let ref: String
		let items: [ServiceAlert]
	}

	struct Nearby: Decodable, Sendable, Located {
		let latitude: Double
		let longitude: Double
		let departures: NearbyDepartures?
	}

	private struct Header: Decodable {
		let type: String
		let version: Int?
	}

	init(from decoder: any Decoder) throws {
		let header = try Header(from: decoder)
		self = header.type == "hello" ? .hello(version: header.version ?? 0) : .update(try Update(from: decoder))
	}
}

import ActivityKit
import Foundation

nonisolated struct FollowAttributes: ActivityAttributes {
	static let updateLifetime: TimeInterval = 300

	struct ContentState: Codable, Hashable, Sendable {
		struct Line: Codable, Hashable, Sendable {
			let number: String
			let cartridgeHref: String?
			let color: String?
			let textColor: String?
			let type: String?

			var colors: LineColors { .init(fill: color, text: textColor) }
		}

		struct Stop: Codable, Hashable, Sendable {
			let name: String
			let platform: String?
			let time: Int
			let localTime: String
			let isRealtime: Bool

			var date: Date { .init(timeIntervalSince1970: TimeInterval(time)) }

			func isImminent(at now: Date) -> Bool { date.timeIntervalSince(now) < 60 }
		}

		var line: Line?
		var destination: String?
		var vehicleNumber: String?
		var vehicleType: String?
		var missionCode: String?
		var voitureNumber: String?
		var delay: Int?
		var departedAt: Int?
		var recordedAt: Int?
		var passedStops: [Stop]?
		var stops: [Stop]
		var hiddenStopCount: Int
		var startsAtOrigin: Bool?
		var isAtStop: Bool
		var isImminent: Bool?
		var isOver: Bool

		var lineType: VehicleType? { line?.type.flatMap(VehicleType.init) }
		var type: VehicleType? { .known(vehicleType.flatMap(VehicleType.init), orOfLine: lineType) }
	}

	let journeyId: String
}

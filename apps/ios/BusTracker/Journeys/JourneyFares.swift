import Foundation

nonisolated struct JourneyFares: Decodable, Equatable, Sendable {
	struct Zone: Decodable, Equatable, Identifiable, Sendable {
		let id: String
		let name: String
	}

	struct CallZones: Decodable, Equatable, Sendable {
		let stopOrder: Int
		let zoneIds: [String]
	}

	enum MediaType: String, OpenEnum, Sendable {
		case none = "NONE", paper = "PAPER", transitCard = "TRANSIT_CARD", bankCard = "BANK_CARD", app = "APP"
		case unknown = "UNKNOWN"
	}

	struct Media: Decodable, Hashable, Sendable {
		struct Method: Hashable, Sendable {
			let type: MediaType
			let name: String?
		}

		private let type: MediaType
		private let name: String?
		let amount: Double

		var method: Method { .init(type: type, name: name) }
	}

	struct Fare: Decodable, Equatable, Sendable {
		let from: String?
		let to: String?
		@Defaulted var bothWays: Bool
		let name: String
		let amount: Double
		let currency: String
		let media: [Media]

		fileprivate func links(_ origin: [String], _ destination: [String]) -> Bool { covers(from, origin) && covers(to, destination) }

		private func covers(_ zone: String?, _ zoneIds: [String]) -> Bool { zone.map(zoneIds.contains) ?? zoneIds.isEmpty }

		func label(_ amount: Double? = nil) -> String { (amount ?? self.amount).price(in: currency) }
	}

	let zones: [Zone]
	let calls: [CallZones]
	let fares: [Fare]

	func zone(_ id: String?) -> Zone? { zones.first { $0.id == id } }

	func zoneIds(at stopOrder: Int) -> [String] { calls.first { $0.stopOrder == stopOrder }?.zoneIds ?? [] }

	func range(boardingAt stopOrder: Int?) -> PriceRange? {
		let reachable = stopOrder.map(amounts(boardingAt:)) ?? []
		return .init(of: reachable.isEmpty ? fares.map(\.amount) : reachable, currency: fares.first?.currency)
	}

	private func amounts(boardingAt stopOrder: Int) -> [Double] {
		let origin = zoneIds(at: stopOrder)
		return calls.filter { $0.stopOrder > stopOrder }.compactMap { call in
			fares.filter { $0.links(origin, call.zoneIds) || ($0.bothWays && $0.links(call.zoneIds, origin)) }.map(\.amount).min()
		}
	}
}

nonisolated struct PriceRange: Equatable, Sendable {
	private let lower: Double
	private let upper: Double
	let currency: String

	init?(of amounts: [Double], currency: String?) {
		guard let lower = amounts.min(), let upper = amounts.max(), let currency else { return nil }
		self.lower = lower
		self.upper = upper
		self.currency = currency
	}

	var label: String {
		let digits = [lower, upper].allSatisfy { $0 == $0.rounded() } ? 0 : 2
		let price = { (amount: Double) in amount.formatted(.currency(code: currency).precision(.fractionLength(digits))) }
		guard lower < upper else { return upper.price(in: currency) }
		let number = { (amount: Double) in amount.formatted(.number.precision(.fractionLength(digits))) }
		let highest = price(upper)
		return highest.first?.isNumber == true ? "\(number(lower))–\(highest)" : "\(price(lower))–\(number(upper))"
	}
}

nonisolated extension Double {
	fileprivate func price(in currency: String) -> String {
		self == 0 ? String(localized: "Gratuit") : formatted(.currency(code: currency).precision(.fractionLength(2)))
	}
}

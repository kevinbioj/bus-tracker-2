import Foundation

enum Freshness {
	static let refreshInterval = 15.0
	fileprivate static let maximumAge = 120.0
}

struct Refreshed<Value: Sendable> {
	private(set) var state = Remote<Value>.loading
	private var loadedAt = Date.distantPast

	var isOutdated: Bool { loadedAt.timeIntervalSinceNow < -Freshness.maximumAge }

	mutating func receive(_ value: Value?) {
		if let value {
			state = .loaded(value)
			loadedAt = .now
		} else if isOutdated {
			state = .unavailable
		}
	}
}

nonisolated enum Remote<Value: Sendable>: Sendable {
	case loading, loaded(Value), unavailable

	var value: Value? { if case .loaded(let value) = self { value } else { nil } }
	var isUnavailable: Bool { if case .unavailable = self { true } else { false } }

	mutating func receive(_ update: Value?) {
		if let update { self = .loaded(update) } else if value == nil { self = .unavailable }
	}
}

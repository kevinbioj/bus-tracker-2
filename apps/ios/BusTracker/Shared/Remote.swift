/// Valeur tenue à jour par le serveur, qui peut aussi signaler qu'elle n'existe pas ou plus.
nonisolated enum Remote<Value: Sendable>: Sendable {
	case loading, loaded(Value), unavailable

	var value: Value? { if case .loaded(let value) = self { value } else { nil } }
	var isUnavailable: Bool { if case .unavailable = self { true } else { false } }

	/// Une valeur déjà reçue reste affichée quand le serveur ne l'a plus.
	mutating func receive(_ update: Value?) {
		if let update { self = .loaded(update) } else if value == nil { self = .unavailable }
	}
}

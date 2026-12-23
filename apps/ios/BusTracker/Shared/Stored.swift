import Foundation

/// Valeur que les préférences de l'app savent conserver.
protocol Storable {
	init?(stored: Any)
	var stored: Any { get }
}

extension Storable {
	init?(stored: Any) {
		guard let value = stored as? Self else { return nil }
		self = value
	}

	var stored: Any { self }
}

extension Bool: Storable {}
extension Int: Storable {}
extension String: Storable {}

extension Storable where Self: RawRepresentable, RawValue: Storable {
	init?(stored: Any) {
		guard let value = RawValue(stored: stored).flatMap(Self.init(rawValue:)) else { return nil }
		self = value
	}

	var stored: Any { rawValue.stored }
}

extension Set: Storable where Element: Storable {
	init?(stored: Any) {
		guard let values = stored as? [Any] else { return nil }
		self.init(values.compactMap(Element.init(stored:)))
	}

	var stored: Any { map(\.stored) }
}

/// Préférence observable, conservée d'un lancement à l'autre sous la clé donnée.
@propertyWrapper
@Observable
final class Stored<Value: Storable> {
	@ObservationIgnored private let key: String

	var wrappedValue: Value {
		didSet { UserDefaults.standard.set(wrappedValue.stored, forKey: key) }
	}

	init(wrappedValue: Value, _ key: String) {
		self.key = key
		self.wrappedValue = UserDefaults.standard.object(forKey: key).flatMap(Value.init(stored:)) ?? wrappedValue
	}
}

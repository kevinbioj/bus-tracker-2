import Foundation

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

extension Dictionary: Storable where Key == String, Value: Storable {
	init?(stored: Any) {
		guard let values = stored as? [String: Any] else { return nil }
		self = values.compactMapValues(Value.init(stored:))
	}

	var stored: Any { mapValues(\.stored) }
}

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

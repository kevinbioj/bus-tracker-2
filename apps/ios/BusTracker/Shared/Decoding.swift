import Foundation

/// Énumération de l'API : une valeur ajoutée côté serveur devient `unknown` et n'empêche pas de décoder le
/// reste de la réponse.
nonisolated protocol OpenEnum: RawRepresentable, Decodable where RawValue == String {
	static var unknown: Self { get }
}

nonisolated extension OpenEnum {
	init(from decoder: any Decoder) throws {
		self = Self(rawValue: try decoder.singleValueContainer().decode(String.self)) ?? .unknown
	}
}

nonisolated protocol DefaultWhenAbsent: Decodable {
	static var whenAbsent: Self { get }
}

nonisolated extension Bool: DefaultWhenAbsent {
	static var whenAbsent: Bool { false }
}

nonisolated extension Array: DefaultWhenAbsent where Element: Decodable {
	static var whenAbsent: [Element] { [] }
}

/// Champ que l'API omet quand il ne vaut rien : `false`, ou une liste vide.
@propertyWrapper
nonisolated struct Defaulted<Value: DefaultWhenAbsent>: Decodable {
	let wrappedValue: Value

	init(wrappedValue: Value) { self.wrappedValue = wrappedValue }

	init(from decoder: any Decoder) throws { wrappedValue = try Value(from: decoder) }
}

nonisolated extension Defaulted: Equatable where Value: Equatable {}
nonisolated extension Defaulted: Sendable where Value: Sendable {}

nonisolated extension KeyedDecodingContainer {
	func decode<Value>(_ type: Defaulted<Value>.Type, forKey key: Key) throws -> Defaulted<Value> {
		try decodeIfPresent(type, forKey: key) ?? .init(wrappedValue: .whenAbsent)
	}

	func decode<Value>(_ type: Lossy<Value>.Type, forKey key: Key) throws -> Lossy<Value> {
		try decodeIfPresent(type, forKey: key) ?? .init(wrappedValue: nil)
	}
}

/// Valeur facultative dont une forme inattendue ne doit pas invalider l'objet qui la porte.
@propertyWrapper
nonisolated struct Lossy<Value: Decodable>: Decodable {
	let wrappedValue: Value?

	init(wrappedValue: Value?) { self.wrappedValue = wrappedValue }

	init(from decoder: any Decoder) throws { wrappedValue = try? Value(from: decoder) }
}

nonisolated extension Lossy: Equatable where Value: Equatable {}
nonisolated extension Lossy: Sendable where Value: Sendable {}

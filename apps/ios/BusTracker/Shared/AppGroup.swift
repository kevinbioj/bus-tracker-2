import Foundation

/// Espace commun à l'app et à ses widgets, qui tournent dans un autre processus. Déclaré dans `BusTracker.entitlements`.
nonisolated enum AppGroup {
	private static let identifier = "group.fr.kevinbioj.bustracker"
	private static var defaults: UserDefaults? { UserDefaults(suiteName: identifier) }

	static func read<Value: Decodable>(_ key: String) -> Value? {
		defaults?.data(forKey: key).flatMap { try? JSONDecoder().decode(Value.self, from: $0) }
	}

	static func write(_ value: some Encodable, _ key: String) { defaults?.set(try? JSONEncoder().encode(value), forKey: key) }

	static let caches: URL = {
		let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: identifier)
		let directory = container?.appending(path: "Library/Caches") ?? .cachesDirectory
		try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
		return directory
	}()
}

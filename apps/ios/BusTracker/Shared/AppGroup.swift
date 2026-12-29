import Foundation

/// Espace commun à l'app et à ses widgets, qui tournent dans un autre processus. Déclaré dans `BusTracker.entitlements`.
nonisolated enum AppGroup {
	static let identifier = "group.fr.kevinbioj.bustracker"
	static var defaults: UserDefaults? { UserDefaults(suiteName: identifier) }

	static let caches: URL = {
		let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: identifier)
		let directory = container?.appending(path: "Library/Caches") ?? .cachesDirectory
		try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
		return directory
	}()
}

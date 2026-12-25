import Foundation

/// Espace commun à l'app et à ses widgets, qui tournent dans un autre processus. Déclaré dans `BusTracker.entitlements`.
nonisolated enum AppGroup {
	static let identifier = "group.fr.kevinbioj.bustracker"
	static var defaults: UserDefaults? { UserDefaults(suiteName: identifier) }
}

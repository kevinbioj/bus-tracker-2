import CoreLocation

/// Position de l'utilisateur, pour classer les arrêts que proposent les réglages d'un widget.
@MainActor
final class UserPosition: NSObject {
	private static let shared = UserPosition()
	private static let maximumAge: TimeInterval = 300
	private static let maximumWait = 0.4
	private static let checkInterval = 0.05

	private let manager = CLLocationManager()

	private override init() {
		super.init()
		manager.delegate = self
		manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
	}

	/// Rien sans autorisation, ou si la position tarde : iOS n'ouvre la liste qu'une fois remplie, et un appui resté sans effet
	/// en appelle un autre, qui la fait échouer. La demande se poursuit, pour la recherche suivante.
	static func current() async -> CLLocation? { await shared.current() }

	private func current() async -> CLLocation? {
		guard [.authorizedWhenInUse, .authorizedAlways].contains(manager.authorizationStatus) else { return nil }
		if let recent { return recent }
		manager.requestLocation()
		for _ in 0..<Int(Self.maximumWait / Self.checkInterval) {
			try? await Task.sleep(for: .seconds(Self.checkInterval))
			if let recent { return recent }
		}
		return manager.location
	}

	private var recent: CLLocation? {
		manager.location.flatMap { $0.timestamp.timeIntervalSinceNow > -Self.maximumAge ? $0 : nil }
	}
}

/// Exigé par `requestLocation`. Le gestionnaire retient lui-même la position reçue.
extension UserPosition: CLLocationManagerDelegate {
	nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {}
	nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: any Error) {}
}

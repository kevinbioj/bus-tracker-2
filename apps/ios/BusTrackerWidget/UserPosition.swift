import CoreLocation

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

	static func current() async -> CLLocation? { await shared.current() }

	static func lastKnown() -> CLLocation? { shared.lastKnown() }

	private func lastKnown() -> CLLocation? {
		guard isAuthorized else { return nil }
		if recent == nil { manager.requestLocation() }
		return manager.location
	}

	private func current() async -> CLLocation? {
		let known = lastKnown()
		guard isAuthorized, recent == nil else { return known }
		for _ in 0..<Int(Self.maximumWait / Self.checkInterval) {
			try? await Task.sleep(for: .seconds(Self.checkInterval))
			if let recent { return recent }
		}
		return manager.location
	}

	private var isAuthorized: Bool { [.authorizedWhenInUse, .authorizedAlways].contains(manager.authorizationStatus) }

	private var recent: CLLocation? {
		manager.location.flatMap { $0.timestamp.timeIntervalSinceNow > -Self.maximumAge ? $0 : nil }
	}
}

/// Exigé par `requestLocation`. Le gestionnaire retient lui-même la position reçue.
extension UserPosition: CLLocationManagerDelegate {
	nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {}
	nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: any Error) {}
}

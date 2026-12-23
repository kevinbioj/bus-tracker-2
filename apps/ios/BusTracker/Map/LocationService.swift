import CoreLocation

@Observable
final class LocationService: NSObject, CLLocationManagerDelegate {
	private(set) var status: CLAuthorizationStatus
	@ObservationIgnored private let manager = CLLocationManager()
	@ObservationIgnored private var waiting: [CheckedContinuation<Void, Never>] = []

	override init() {
		status = manager.authorizationStatus
		super.init()
		manager.delegate = self
	}

	var isAuthorized: Bool { status == .authorizedWhenInUse || status == .authorizedAlways }
	var coordinate: CLLocationCoordinate2D? { manager.location?.coordinate }

	/// Demande l'accès s'il n'a jamais été demandé ; renvoie vrai s'il est accordé.
	func authorize() async -> Bool {
		if status == .notDetermined {
			await withCheckedContinuation {
				waiting.append($0)
				manager.requestWhenInUseAuthorization()
			}
		}
		return isAuthorized
	}

	nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
		let status = manager.authorizationStatus
		MainActor.assumeIsolated {
			self.status = status
			guard status != .notDetermined else { return }
			waiting.forEach { $0.resume() }
			waiting = []
		}
	}
}

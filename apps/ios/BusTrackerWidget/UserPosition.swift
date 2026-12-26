import CoreLocation

/// Position de l'utilisateur, pour classer les arrêts que proposent les réglages d'un widget.
@MainActor
enum UserPosition {
	private static let maximumAge: TimeInterval = 300
	private static let maximumWait = Duration.seconds(2)
	private static let manager = CLLocationManager()

	/// Rien sans autorisation, ou si la position tarde : la liste ne doit pas l'attendre.
	static func current() async -> CLLocation? {
		guard [.authorizedWhenInUse, .authorizedAlways].contains(manager.authorizationStatus) else { return nil }
		if let known = manager.location, known.timestamp.timeIntervalSinceNow > -maximumAge { return known }
		// Dans un processus neuf, le gestionnaire ne connaît encore aucune position.
		let found = await withTaskGroup(of: CLLocation?.self) { group in
			group.addTask { await firstUpdate() }
			group.addTask {
				try? await Task.sleep(for: maximumWait)
				return nil
			}
			defer { group.cancelAll() }
			return await group.next() ?? nil
		}
		return found ?? manager.location
	}

	private nonisolated static func firstUpdate() async -> CLLocation? {
		do {
			for try await update in CLLocationUpdate.liveUpdates() {
				if let location = update.location { return location }
			}
		} catch {}
		return nil
	}
}

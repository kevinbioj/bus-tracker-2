import Foundation
import PostHog

/// Mesure d'usage. Sans clé (compilation Debug, dépôt fraîchement cloné), rien n'est envoyé.
enum Analytics {
	/// Distingue les apps du site, qui partage le même projet PostHog et ne renseigne pas cette propriété.
	private nonisolated static let platform = ["app_platform": "ios"]

	static func start() {
		guard let key = Bundle.main.object(forInfoDictionaryKey: "PostHogKey") as? String, !key.isEmpty else { return }
		let config = PostHogConfig(projectToken: key, host: "https://eu.i.posthog.com")
		// Personne n'a de compte dans l'app : sans ce réglage, ses utilisateurs n'auraient pas de profil où lire la plateforme.
		config.personProfiles = .always
		// Le SDK ne connaît que des contrôleurs UIKit, dont les noms ne disent rien des écrans SwiftUI.
		config.captureScreenViews = false
		// Toucher plusieurs fois une carte pour zoomer n'a rien d'un geste d'agacement.
		config.rageClickConfig.enabled = false
		config.surveys = false
		config.preloadFeatureFlags = false
		config.capturePushNotificationSubscriptions = false
		config.capturePushNotificationOpened = false
		// Et non `register`, qui n'agit qu'après `setup` et manquerait l'événement d'installation.
		config.setBeforeSend { event in
			event.properties.merge(platform) { $1 }
			return event
		}
		PostHogSDK.shared.setup(config)
		PostHogSDK.shared.setPersonProperties(userPropertiesToSet: platform)
	}

	fileprivate static func capture(_ event: String, _ properties: [String: Any?]) {
		PostHogSDK.shared.capture(event, properties: properties.compactMapValues { $0 })
	}
}

/// Le lancement, lui, est relevé par le SDK (`Application Opened`).
extension AppModel {
	func trackFilter(_ filter: MapFilter) {
		Analytics.capture("map_filtered", [
			"filter_type": filter.selectsLines ? "line" : "network",
			"network_id": filter.networkId,
			"network_name": catalog.network(filter.networkId)?.name,
			"line_ids": filter.selectsLines ? filter.lineIds : nil,
			"line_numbers": filter.selectsLines ? filter.lineIds.compactMap { catalog.line($0)?.number } : nil,
		])
	}

	/// À appeler avant d'ouvrir l'écran : revenir à un arrêt déjà affiché n'est pas une ouverture.
	func trackStop(opening route: Route) {
		guard case .stop(let ref) = route, sheet.top != route else { return }
		Task {
			// Le nom de l'arrêt arrive avec son tableau, sauf si l'utilisateur est reparti avant.
			for await (board, isOpen) in Observations({ (self.live.knownBoard(self.boardKey(for: ref)), self.sheet.stopRef == ref) })
			where board != nil || !isOpen {
				Analytics.capture("stop_departures_opened", [
					"stop_ref": ref,
					"stop_name": board?.name,
					"platform_code": board?.stopPoint?.platformCode,
					"network_ids": board?.stop.networkIds,
				])
				return
			}
		}
	}

	func trackFollow() {
		guard let id = sheet.journeyId else { return }
		let journey = live.journeys[id]?.details.value
		Analytics.capture("vehicle_followed", [
			"journey_id": id,
			"vehicle_id": journey?.vehicle?.id,
			"vehicle_number": journey?.vehicle?.number,
			"network_id": journey?.networkId,
			"network_name": catalog.network(journey?.networkId)?.name,
			"line_id": journey?.lineId,
			"line_number": catalog.line(journey?.lineId)?.number,
		])
	}
}

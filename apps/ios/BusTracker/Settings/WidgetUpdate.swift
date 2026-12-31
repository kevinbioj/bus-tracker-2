import WidgetKit

extension AppModel {
	/// iOS ne rafraîchit de lui-même un widget que quelques fois par heure.
	func updateWidgets() {
		widgetSettings.save()
		WidgetCenter.shared.reloadAllTimelines()
	}

	var widgetSettings: WidgetSettings {
		.init(
			timeFormat: settings.timeFormat, countries: settings.countries, favoriteStops: settings.favoriteStations,
			showsVehicleNumber: settings.showVehicleNumber, showsVoitureNumber: settings.showVoitureNumber,
			recordedTimeFormat: settings.recordedTimeFormat)
	}

	@discardableResult
	func keepFavoriteStopsForWidgets() async -> [StopResult] {
		if settings.favoriteStations.isEmpty { return [] }
		async let networks = API.fetchOrRecall(.networks)
		let stops = await API.fetchOrRecall(.stops(settings.favoriteStations))?.items ?? []
		_ = await networks
		return stops
	}

	func convertWidgetImages() async {
		let favorites = await keepFavoriteStopsForWidgets()
		let hrefs = SharedImages.wanted.union(favorites.flatMap(\.lines).compactMap(\.cartridgeHref))
		for href in hrefs {
			if !SharedImages.contains(href) { _ = await ImageStore.shared.image(href) }
			SharedImages.wanted.remove(href)
		}
	}
}

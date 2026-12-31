import WidgetKit

extension AppModel {
	func keepWidgetsInSync() {
		keep(\.widgetSettings) { model, settings in
			settings.save()
			model.followActivity.refresh()
		}
	}

	/// iOS ne rafraîchit de lui-même un widget que quelques fois par heure.
	func refreshWidgets() async {
		WidgetCenter.shared.reloadAllTimelines()
		_ = await WidgetSuggestions.refresh(widgetSettings)
	}

	func prepareWidgets() async {
		let favorites = await WidgetSuggestions.refresh(widgetSettings)
		let hrefs = SharedImages.wanted.union(favorites.flatMap(\.lines).compactMap(\.cartridgeHref))
		for href in hrefs {
			if !SharedImages.contains(href) { _ = await ImageStore.shared.image(href) }
			SharedImages.wanted.remove(href)
		}
	}

	private var widgetSettings: WidgetSettings {
		.init(
			timeFormat: settings.timeFormat, countries: settings.countries, favoriteStops: settings.favoriteStations,
			showsVehicleNumber: settings.showVehicleNumber, showsVoitureNumber: settings.showVoitureNumber,
			recordedTimeFormat: settings.recordedTimeFormat)
	}
}

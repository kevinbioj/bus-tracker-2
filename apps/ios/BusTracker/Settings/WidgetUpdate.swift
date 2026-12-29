import WidgetKit

extension AppModel {
	/// iOS ne rafraîchit de lui-même un widget que quelques fois par heure.
	func updateWidgets() {
		WidgetSettings(
			timeFormat: settings.timeFormat, countries: settings.countries, favoriteStops: settings.favoriteStops
		).save()
		WidgetCenter.shared.reloadAllTimelines()
	}

	func convertWidgetImages() async {
		let favorites = await loadFavoriteStops() ?? []
		let hrefs = SharedImages.wanted.union(favorites.flatMap(\.lines).compactMap(\.cartridgeHref))
		for href in hrefs {
			if !SharedImages.contains(href) { _ = await ImageStore.shared.image(href) }
			SharedImages.wanted.remove(href)
		}
	}
}

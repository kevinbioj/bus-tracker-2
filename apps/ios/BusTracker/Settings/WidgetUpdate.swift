import WidgetKit

extension AppModel {
	/// Quand on quitte l'app, vers un écran où un widget peut attendre : iOS ne le rafraîchit de lui-même que quelques
	/// fois par heure.
	func updateWidgets() {
		WidgetSettings(
			absoluteTimes: settings.absoluteTimes, countries: settings.countries, favoriteStops: settings.favoriteStops
		).save()
		WidgetCenter.shared.reloadAllTimelines()
	}

	/// Ceux qui ont manqué à un widget, et d'avance ceux des arrêts favoris, que propose d'abord son réglage. Les widgets les
	/// découvriront en quittant l'app.
	func convertWidgetImages() async {
		var hrefs = SharedImages.wanted
		if !settings.favoriteStops.isEmpty, let found = await API.fetch(.stops(settings.favoriteStops.sorted().prefix(100))) {
			hrefs.formUnion(found.items.flatMap(\.networks).flatMap(\.lines).compactMap(\.cartridgeHref))
		}
		for href in hrefs {
			if !SharedImages.contains(href) { _ = await ImageStore.shared.image(href) }
			SharedImages.wanted.remove(href)
		}
	}
}

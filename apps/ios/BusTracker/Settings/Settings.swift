import Foundation

enum PathDisplay: String { case disabled, journeys, journeysAndLines }

extension PathDisplay: Storable {}

extension TimeFormat: Storable {
	/// Ce réglage était un booléen, faux par défaut : seul un choix de l'heure absolue est à reprendre.
	fileprivate static func initial(formerKey: String) -> TimeFormat {
		UserDefaults.standard.bool(forKey: formerKey) ? .absolute : .auto
	}
}

/// Préférences, avec les mêmes valeurs par défaut que la version web.
final class Settings: Observable {
	@Stored("map-theme") var mapTheme = MapTheme.auto
	@Stored("map-background") var mapBackground = MapBackground.standard
	@Stored("geolocate-on-start") var geolocateOnStart = true
	@Stored("displayed-position-types") var positionKinds = Set(PositionKind.allCases)
	@Stored("preview-vehicle-number") var showVehicleNumber = false
	@Stored("path-display-mode") var pathDisplay = PathDisplay.journeysAndLines
	@Stored("show-journey-stops") var showJourneyStops = true
	@Stored("show-stops") var showStops = true
	@Stored("show-stop-lines") var showStopLines = true
	@Stored("show-stop-code") var showStopCode = false
	@Stored("time-format") var timeFormat = TimeFormat.initial(formerKey: "absolute-times")
	@Stored("recorded-time-format") var recordedTimeFormat = TimeFormat.initial(formerKey: "absolute-recorded-time")
	@Stored("show-voiture-number") var showVoitureNumber = false
	@Stored("show-wheelchair") var showWheelchair = false
	@Stored("show-bikes") var showBikes = false
	@Stored("only-networks-with-history") var onlyNetworksWithHistory = true
	@Stored("displayed-countries") var countries = WidgetSettings.defaultCountries
	@Stored("favorite-networks") var favoriteNetworks: Set<Int> = []
	@Stored("favorite-lines") var favoriteLines: Set<Int> = []
	@Stored("favorite-stops") var favoriteStops: Set<String> = []
	@Stored("favorite-platforms") var favoritePlatforms: [String: String] = [:]
	@Stored("read-announcements") var readAnnouncements: Set<Int> = []
	@Stored("onboarding-seen") var hasSeenOnboarding = false

	var favoriteStations: Set<String> { favoriteStops.union(favoritePlatforms.values) }
}

import Foundation

nonisolated enum MapTheme: String, Sendable { case auto, light, dark }
nonisolated enum MapBackground: String, Sendable { case standard, satellite }
enum PathDisplay: String { case disabled, journeys, journeysAndLines }

extension MapTheme: Storable {}
extension MapBackground: Storable {}
extension PathDisplay: Storable {}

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
	@Stored("absolute-times") var absoluteTimes = false
	@Stored("absolute-recorded-time") var absoluteRecordedTime = false
	@Stored("show-voiture-number") var showVoitureNumber = false
	@Stored("show-wheelchair") var showWheelchair = false
	@Stored("show-bikes") var showBikes = false
	@Stored("only-networks-with-history") var onlyNetworksWithHistory = true
	@Stored("displayed-countries") var countries: Set<String> = ["FR"]
	@Stored("favorite-networks") var favoriteNetworks: Set<Int> = []
	@Stored("read-announcements") var readAnnouncements: Set<Int> = []
}

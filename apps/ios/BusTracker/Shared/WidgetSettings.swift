import Foundation

/// Réglages dont les widgets se servent, que l'app leur recopie : ils n'ont pas accès à ses préférences.
nonisolated struct WidgetSettings: Codable, Equatable {
	private static let key = "widget-settings"

	static let defaultCountries: Set<String> = ["FR"]

	var timeFormat = TimeFormat.auto
	var countries = defaultCountries
	var favoriteStops: Set<String> = []
	var showsVehicleNumber: Bool?
	var showsVoitureNumber: Bool?
	var recordedTimeFormat: TimeFormat?

	static var current: WidgetSettings {
		AppGroup.defaults?.data(forKey: key).flatMap { try? JSONDecoder().decode(Self.self, from: $0) } ?? .init()
	}

	func save() { AppGroup.defaults?.set(try? JSONEncoder().encode(self), forKey: Self.key) }
}

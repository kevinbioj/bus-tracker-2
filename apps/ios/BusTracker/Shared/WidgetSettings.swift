import Foundation

/// Réglages dont les widgets se servent, que l'app leur recopie : ils n'ont pas accès à ses préférences.
nonisolated struct WidgetSettings: Encodable, Equatable {
	private static let key = "widget-settings"

	static let defaultCountries: Set<String> = ["FR"]

	var timeFormat = TimeFormat.auto
	var countries = defaultCountries
	var favoriteStops: Set<String> = []
	var showsVehicleNumber = false
	var showsVoitureNumber = false
	var recordedTimeFormat = TimeFormat.auto

	static var current: WidgetSettings { AppGroup.read(key) ?? .init() }

	func save() { AppGroup.write(self, Self.key) }
}

nonisolated extension WidgetSettings: Decodable {
	init(from decoder: any Decoder) throws {
		let container = try decoder.container(keyedBy: CodingKeys.self)
		self.init()
		timeFormat = try container.decodeIfPresent(TimeFormat.self, forKey: .timeFormat) ?? timeFormat
		countries = try container.decodeIfPresent(Set<String>.self, forKey: .countries) ?? countries
		favoriteStops = try container.decodeIfPresent(Set<String>.self, forKey: .favoriteStops) ?? favoriteStops
		showsVehicleNumber = try container.decodeIfPresent(Bool.self, forKey: .showsVehicleNumber) ?? showsVehicleNumber
		showsVoitureNumber = try container.decodeIfPresent(Bool.self, forKey: .showsVoitureNumber) ?? showsVoitureNumber
		recordedTimeFormat = try container.decodeIfPresent(TimeFormat.self, forKey: .recordedTimeFormat) ?? recordedTimeFormat
	}
}

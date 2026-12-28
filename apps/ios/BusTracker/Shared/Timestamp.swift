import Foundation

nonisolated enum TimeFormat: String, Codable, Sendable {
	case auto
	case relative, absolute

	func isAbsolute(_ date: Date, at now: Date) -> Bool {
		switch self {
		case .auto: abs(date.timeIntervalSince(now)) >= 3600
		case .relative: false
		case .absolute: true
		}
	}
}

nonisolated struct Timestamp: Decodable, Hashable, Sendable {
	static let minuteUnit = " min"

	let date: Date
	/// Heure locale de l'arrêt, telle qu'écrite : la convertir donnerait celle du visiteur.
	let localTime: String

	init(from decoder: any Decoder) throws {
		let container = try decoder.singleValueContainer()
		let text = try container.decode(String.self)
		guard let date = Self.parse(text) else {
			throw DecodingError.dataCorruptedError(in: container, debugDescription: "Date illisible : \(text)")
		}
		self.date = date
		localTime = String(text.dropFirst(11).prefix(5))
	}

	private init(date: Date, localTime: String) {
		self.date = date
		self.localTime = localTime
	}

	func advanced(by seconds: TimeInterval) -> Timestamp {
		let parts = localTime.split(separator: ":").compactMap { Int($0) }
		guard parts.count == 2 else { return .init(date: date.addingTimeInterval(seconds), localTime: localTime) }
		let day = 24 * 60
		let minutes = ((parts[0] * 60 + parts[1] + Int((seconds / 60).rounded(.down))) % day + day) % day
		return .init(date: date.addingTimeInterval(seconds), localTime: String(format: "%02d:%02d", minutes / 60, minutes % 60))
	}

	/// L'API renvoie tantôt de l'ISO 8601, tantôt un `Temporal.ZonedDateTime` (`…+01:00[Europe/Paris]`),
	/// avec parfois des nanosecondes : ni l'un ni l'autre n'est compris par Foundation.
	private static func parse(_ value: String) -> Date? {
		var text = value.prefix { $0 != "[" }
		if let dot = text.firstIndex(of: ".") {
			let end = text[text.index(after: dot)...].firstIndex { !$0.isNumber } ?? text.endIndex
			text.removeSubrange(dot..<end)
		}
		return try? Date(String(text), strategy: .iso8601)
	}

	func time(in timeZone: TimeZone) -> String { date.formatted("HH:mm", in: timeZone) }

	/// À l'heure dite, un véhicule est encore là : il a une minute pour partir.
	func hasPassed(at now: Date) -> Bool { date < now.addingTimeInterval(-60) }

	func label(_ format: TimeFormat, now: Date, imminent: String) -> String {
		if format.isAbsolute(date, at: now) { return localTime }
		let minutes = Int(date.timeIntervalSince(now) / 60)
		return minutes < 1 ? imminent : Self.duration(minutes: minutes)
	}

	static func duration(minutes: Int) -> String {
		minutes < 60 ? "\(minutes)\(minuteUnit)" : "\(minutes / 60)h\(String(format: "%02d", minutes % 60))"
	}
}

nonisolated extension Timestamp? {
	func time(in timeZone: TimeZone) -> String { self?.time(in: timeZone) ?? "--:--" }
}

nonisolated extension Locale {
	static let french = Locale(identifier: "fr_FR")
}

nonisolated extension Date {
	static let dayPattern = "dd/MM/yyyy"
	static let isoDayPattern = "yyyy-MM-dd"

	func formatted(_ pattern: String, in timeZone: TimeZone = .current) -> String {
		let formatter = DateFormatter()
		formatter.locale = .french
		formatter.timeZone = timeZone
		formatter.dateFormat = pattern
		return formatter.string(from: self)
	}
}

/// Jours (`2026-12-23`) et mois (`2026-12`), que l'API échange comme des identifiants.
nonisolated enum CalendarLabel {
	static var today: String { Date.now.formatted(Date.isoDayPattern) }

	static func month(_ month: String) -> String { format(month, from: "yyyy-MM", to: "MMMM yyyy").capitalizedFirst }
	static func weekday(_ day: String) -> String { format(day, from: Date.isoDayPattern, to: "EEE") }
	static func dayNumber(_ day: String) -> String { format(day, from: Date.isoDayPattern, to: "d") }

	private static func format(_ value: String, from pattern: String, to output: String) -> String {
		let parser = DateFormatter()
		parser.locale = Locale(identifier: "en_US_POSIX")
		parser.dateFormat = pattern
		return parser.date(from: value)?.formatted(output) ?? value
	}
}

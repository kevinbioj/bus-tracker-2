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

nonisolated enum TimeText: Sendable {
	case clock(String), minutes(Int)

	var isImminent: Bool { if case .minutes(let minutes) = self { minutes < 1 } else { false } }
	var isInMinutes: Bool { if case .minutes(let minutes) = self { minutes < 60 } else { false } }

	/// Sans l'unité des minutes, qu'un widget n'a pas la place de répéter.
	var value: String {
		switch self {
		case .clock(let time): time
		case .minutes(let minutes) where minutes < 1: "< 1"
		case .minutes(let minutes) where minutes < 60: "\(minutes)"
		case .minutes(let minutes): "\(minutes / 60)h\(String(format: "%02d", minutes % 60))"
		}
	}

	var text: String { isInMinutes ? "\(value) min" : value }
}

nonisolated struct Timestamp: Decodable, Hashable, Sendable {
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

	func time(in timeZone: TimeZone) -> String { date.formatted(Date.timePattern, in: timeZone) }

	/// À l'heure dite, un véhicule est encore là : il a une minute pour partir.
	func hasPassed(at now: Date) -> Bool { date < now.addingTimeInterval(-60) }

	func label(_ format: TimeFormat, now: Date) -> TimeText {
		format.isAbsolute(date, at: now) ? .clock(localTime) : .minutes(Int(date.timeIntervalSince(now) / 60))
	}
}

nonisolated extension Timestamp? {
	func time(in timeZone: TimeZone) -> String { self?.time(in: timeZone) ?? "--:--" }
}

nonisolated extension Locale {
	static let interfaceLanguage = Bundle.main.preferredLocalizations.first ?? "fr"
	static let interface = Locale(identifier: interfaceLanguage == "en" ? "en_GB" : interfaceLanguage)
}

nonisolated extension Date {
	static let dayPattern = localizedPattern("ddMMyyyy")
	static let dayMonthPattern = localizedPattern("ddMM")
	static let longDayPattern = localizedPattern("dMMMMyyyy")
	static let isoDayPattern = "yyyy-MM-dd"
	static let timePattern = "HH:mm"
	static let preciseTimePattern = "HH:mm:ss"

	private static func localizedPattern(_ template: String) -> String {
		DateFormatter.dateFormat(fromTemplate: template, options: 0, locale: .interface) ?? template
	}

	func formatted(_ pattern: String, in timeZone: TimeZone = .current) -> String {
		let formatter = DateFormatter()
		formatter.locale = .interface
		formatter.timeZone = timeZone
		formatter.dateFormat = pattern
		return formatter.string(from: self)
	}
}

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

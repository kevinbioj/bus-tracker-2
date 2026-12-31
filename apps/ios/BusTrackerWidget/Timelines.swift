import WidgetKit

struct DeparturesEntry: TimelineEntry {
	enum Content { case unconfigured(hint: String), unavailable, board(Board) }

	/// iOS n'accorde que quelques dizaines de rafraîchissements par jour, à répartir sur les heures où l'on regarde.
	private static let refreshInterval = 15.0 * 60
	private static let quietRefreshInterval = 30.0 * 60
	private static let minimumRefreshInterval = 5.0 * 60
	private static let staleAge = 60.0
	private static let maximumDuration = 60.0 * 60

	let date: Date
	var stopRef: String?
	let content: Content
	var timeFormat = TimeFormat.auto

	func isRealtime(_ passage: Passage, on board: Board) -> Bool {
		passage.departure.isRealtime && date.timeIntervalSince(board.loadedAt) <= Self.refreshInterval
	}

	func isStale(_ board: Board) -> Bool { date.timeIntervalSince(board.loadedAt) >= Self.staleAge }

	func age(of board: Board) -> String { TimeText.minutes(Int(date.timeIntervalSince(board.loadedAt) / 60)).text }

	func time(of passage: Passage) -> TimeText { passage.departure.timeLabel(timeFormat, now: date) }

	static func sample(_ board: Board) -> DeparturesEntry {
		.init(date: .now, content: .board(board), timeFormat: WidgetSettings.current.timeFormat)
	}

	static func unconfigured(_ hint: String, stopRef: String? = nil) -> Timeline<DeparturesEntry> {
		.init(
			entries: [.init(date: .now, stopRef: stopRef, content: .unconfigured(hint: hint))],
			policy: stopRef == nil ? .never : .after(.now.addingTimeInterval(quietRefreshInterval)))
	}

	static func timeline(of board: Board?, at ref: String) -> Timeline<DeparturesEntry> {
		let now = Date.now
		guard let board, board.end > now else {
			return .init(
				entries: [.init(date: now, stopRef: ref, content: .unavailable)],
				policy: .after(now.addingTimeInterval(minimumRefreshInterval)))
		}

		let end = min(board.end, now.addingTimeInterval(maximumDuration))
		let nextMinute = Date(timeIntervalSinceReferenceDate: (now.timeIntervalSinceReferenceDate / 60).rounded(.down) * 60 + 60)
		let minutes = stride(from: nextMinute, to: end, by: 60)
		let stale = [board.loadedAt.addingTimeInterval(staleAge)].filter { $0 > now && $0 < end }
		let timeFormat = WidgetSettings.current.timeFormat
		var entries = ([now] + minutes + stale).sorted().map {
			DeparturesEntry(date: $0, stopRef: ref, content: .board(board), timeFormat: timeFormat)
		}
		// La dernière entrée reste affichée : elle ne doit pas laisser croire à des départs passés.
		entries.append(.init(date: end, stopRef: ref, content: .unavailable))

		let interval = board.passages.isEmpty ? quietRefreshInterval : refreshInterval
		let refresh = max(now.addingTimeInterval(minimumRefreshInterval), min(board.loadedAt.addingTimeInterval(interval), board.end))
		return .init(entries: entries, policy: .after(refresh))
	}
}

struct StopDeparturesProvider: AppIntentTimelineProvider {
	func placeholder(in _: Context) -> DeparturesEntry { .sample(.sample) }

	func snapshot(for intent: DeparturesIntent, in context: Context) async -> DeparturesEntry {
		if context.isPreview, intent.stop == nil { return .sample(.sample) }
		return await timeline(for: intent, in: context).entries[0]
	}

	func timeline(for intent: DeparturesIntent, in _: Context) async -> Timeline<DeparturesEntry> {
		guard let stop = intent.stop?.id else { return DeparturesEntry.unconfigured(String(localized: "Maintenez le widget appuyé pour choisir un arrêt.")) }
		let served = await Board.lines(servedAt: stop)
		let board = await Board.load(stop, directions: intent.directions?.map(\.direction) ?? [], among: served)
		return DeparturesEntry.timeline(of: board, at: stop)
	}
}

struct LineDeparturesProvider: AppIntentTimelineProvider {
	func placeholder(in _: Context) -> DeparturesEntry { .sample(.lineSample) }

	func snapshot(for intent: LineDeparturesIntent, in context: Context) async -> DeparturesEntry {
		if context.isPreview, intent.stop == nil { return .sample(.lineSample) }
		return await timeline(for: intent, in: context).entries[0]
	}

	func timeline(for intent: LineDeparturesIntent, in _: Context) async -> Timeline<DeparturesEntry> {
		guard let stop = intent.stop?.id else {
			return DeparturesEntry.unconfigured(String(localized: "Maintenez le widget appuyé pour choisir un arrêt et une ligne."))
		}
		let served = await Board.lines(servedAt: stop)
		guard let line = intent.line?.id, served.mayInclude(line) else {
			return DeparturesEntry.unconfigured(String(localized: "Maintenez le widget appuyé pour choisir une ligne de cet arrêt."), stopRef: stop)
		}
		return await DeparturesEntry.timeline(of: .load(stop, line: line, among: served), at: stop)
	}
}

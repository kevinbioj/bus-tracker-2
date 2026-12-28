import WidgetKit

struct DeparturesEntry: TimelineEntry {
	enum Content { case unconfigured(hint: String), unavailable, board(Board) }

	/// iOS n'accorde que quelques dizaines de rafraîchissements par jour, à répartir sur les heures où l'on regarde.
	private static let refreshInterval = 15.0 * 60
	private static let quietRefreshInterval = 30.0 * 60
	private static let minimumRefreshInterval = 5.0 * 60
	/// Un relevé plus ancien peut ignorer un retard : le bouton invite alors à actualiser.
	private static let staleAge = 60.0
	/// Un rafraîchissement peut se faire attendre : le décompte continue jusque-là.
	private static let maximumDuration = 60.0 * 60

	let date: Date
	/// Station qu'ouvre le widget.
	var stopRef: String?
	let content: Content

	/// Passé ce délai, iOS a différé le rafraîchissement : ces heures ne méritent plus d'être dites en temps réel.
	func isRealtime(_ passage: Passage, on board: Board) -> Bool {
		passage.departure.isRealtime && date.timeIntervalSince(board.loadedAt) <= Self.refreshInterval
	}

	func isStale(_ board: Board) -> Bool { date.timeIntervalSince(board.loadedAt) >= Self.staleAge }

	/// Temps écoulé depuis le relevé.
	func age(of board: Board) -> String {
		let minutes = Int(date.timeIntervalSince(board.loadedAt) / 60)
		return minutes < 1 ? "< 1\(Timestamp.minuteUnit)" : Timestamp.duration(minutes: minutes)
	}

	static func sample(_ board: Board) -> DeparturesEntry { .init(date: .now, content: .board(board)) }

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
		// Une entrée par minute, à la minute pleine : c'est là que change l'essentiel des décomptes.
		let nextMinute = Date(timeIntervalSinceReferenceDate: (now.timeIntervalSinceReferenceDate / 60).rounded(.down) * 60 + 60)
		let minutes = stride(from: nextMinute, to: end, by: 60)
		// Et une quand le relevé cesse d'être récent : le bouton le dirait sinon avec presque une minute de retard.
		let stale = [board.loadedAt.addingTimeInterval(staleAge)].filter { $0 > now && $0 < end }
		var entries = ([now] + minutes + stale).sorted().map { DeparturesEntry(date: $0, stopRef: ref, content: .board(board)) }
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
		guard let stop = intent.stop?.id else { return DeparturesEntry.unconfigured("Maintenez le widget appuyé pour choisir un arrêt.") }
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
			return DeparturesEntry.unconfigured("Maintenez le widget appuyé pour choisir un arrêt et une ligne.")
		}
		let served = await Board.lines(servedAt: stop)
		// Changer d'arrêt ne vide pas non plus le choix de la ligne.
		guard let line = intent.line?.id, served.isEmpty || served.contains(where: { $0.id == line }) else {
			return DeparturesEntry.unconfigured("Maintenez le widget appuyé pour choisir une ligne de cet arrêt.", stopRef: stop)
		}
		return await DeparturesEntry.timeline(of: .load(stop, line: line, among: served), at: stop)
	}
}

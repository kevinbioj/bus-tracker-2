import SwiftUI

nonisolated struct Announcement: Decodable, Sendable, Identifiable {
	let id: Int
	let title: String
	let content: String?
	private let type: String
	private let publishedAt: Timestamp?
	private let updatedAt: Timestamp

	var isOutage: Bool { type == "OUTAGE" }
	var date: Timestamp { publishedAt ?? updatedAt }
}

@Observable
final class Announcements {
	private(set) var items: [Announcement] = []

	func ensureLoaded() async { await retry(every: 5) { await load() } }

	/// Rien en cas d'échec.
	@discardableResult
	func load() async -> Void? {
		guard let loaded = await API.fetch(.announcements) else { return nil }
		items = loaded
		return ()
	}
}

nonisolated extension Endpoint {
	static var announcements: Endpoint<[Announcement]> { .init("announcements") }
}

extension AppModel {
	var unreadAnnouncementCount: Int { announcements.items.count { !settings.readAnnouncements.contains($0.id) } }
}

struct AnnouncementsView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		let announcements = model.announcements.items
		List(announcements) { announcement in
			VStack(alignment: .leading, spacing: 6) {
				Chip(text: announcement.isOutage ? String(localized: "Incident") : String(localized: "Information"), tone: announcement.isOutage ? .red : .sky)
				Text(announcement.title).font(.achemine(.headline, bold: true))
				if let content = announcement.content { RichText(html: content) }
				Text("Publiée le \(announcement.date.date.formatted(Date.longDayPattern))").font(.achemine(.caption)).foregroundStyle(.secondary)
			}
			.padding(.vertical, 4)
		}
		.overlay { if announcements.isEmpty { ContentUnavailableView("Aucune actualité pour le moment", systemImage: "megaphone") } }
		.navigationTitle("Actualités")
		.refreshable { await model.announcements.load() }
		.onChange(of: announcements.map(\.id), initial: true) { model.settings.readAnnouncements.formUnion($1) }
	}
}

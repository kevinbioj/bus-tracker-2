import Observation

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

	func load() async {
		if let loaded = await API.fetch(.announcements) { items = loaded }
	}
}

nonisolated extension Endpoint {
	static var announcements: Endpoint<[Announcement]> { .init("announcements") }
}

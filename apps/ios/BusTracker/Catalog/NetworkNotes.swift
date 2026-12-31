import SwiftUI

nonisolated struct NetworkNote: Decodable, Sendable, Identifiable {
	let id: Int
	let title: String
	let content: String?
}

nonisolated extension Endpoint {
	static func notes(ofNetwork id: Int) -> Endpoint<[NetworkNote]> { .init("networks", "\(id)", "notes") }
}

extension Catalog {
	func annotated(_ networkIds: [Int]) -> [Int] { networkIds.filter { notes[$0]?.isEmpty == false } }
}

/// L'écran qui le montre charge les notes avec `loadingNotes`.
struct NotesButton<Content: View>: View {
	let networkIds: [Int]
	@ViewBuilder let label: Content
	@Environment(AppModel.self) private var model
	@Environment(\.infoSheet) private var infoSheet

	var body: some View {
		if !model.catalog.annotated(networkIds).isEmpty {
			Button { infoSheet.wrappedValue = .notes(of: networkIds) } label: { label }
				.buttonStyle(.plain)
				.accessibilityLabel("Notes du réseau")
		}
	}
}

extension NotesButton where Content == Chip {
	init(networkIds: [Int], isFolded: Bool = false) {
		self.init(networkIds: networkIds) { Chip(symbol: "info", text: isFolded ? nil : String(localized: "Notes"), tone: .branding) }
	}
}

extension View {
	func loadingNotes(of networkIds: [Int]) -> some View {
		modifier(CatalogLoading(networkIds: networkIds) { await $0.loadNotes(ofNetwork: $1) })
	}
}

extension InfoSheet {
	static func notes(of networkIds: [Int]) -> InfoSheet { .init { NotesView(networkIds: networkIds) } }
}

private struct NotesView: View {
	let networkIds: [Int]
	@Environment(AppModel.self) private var model

	var body: some View {
		let annotated = model.catalog.annotated(networkIds)
		HalfSheet(title: "Notes du réseau") {
			List(annotated, id: \.self) { id in
				if annotated.count > 1 {
					Section(title: "\(model.catalog.network(id)?.name ?? "")") { rows(of: id) }
				} else {
					rows(of: id)
				}
			}
		}
	}

	private func rows(of networkId: Int) -> some View {
		ForEach(model.catalog.notes[networkId] ?? []) { note in
			VStack(alignment: .leading, spacing: 2) {
				Text(note.title).font(.achemine(.headline, bold: true))
				if let content = note.content { RichText(html: content) }
			}
		}
	}
}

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
	/// Ceux de ces réseaux qui ont des notes, parmi celles déjà chargées.
	func annotated(_ networkIds: [Int]) -> [Int] { networkIds.filter { notes[$0]?.isEmpty == false } }
}

/// L'écran qui le montre charge les notes avec `loadingNotes` et présente la feuille avec `presentingInfoSheets`.
struct NotesButton<Content: View>: View {
	let networkIds: [Int]
	@ViewBuilder let label: Content
	@Environment(AppModel.self) private var model
	@Environment(\.infoSheet) private var infoSheet

	var body: some View {
		if !model.catalog.annotated(networkIds).isEmpty {
			Button { infoSheet.wrappedValue = .notes(networkIds: networkIds) } label: { label }
				.buttonStyle(.plain)
				.accessibilityLabel("Notes du réseau")
		}
	}
}

extension NotesButton where Content == Chip {
	init(networkIds: [Int]) {
		self.init(networkIds: networkIds) { Chip(symbol: "info.circle", text: "Notes", tone: .branding) }
	}
}

extension View {
	func loadingNotes(of networkIds: [Int]) -> some View { modifier(NotesLoading(networkIds: networkIds)) }
}

private struct NotesLoading: ViewModifier {
	let networkIds: [Int]
	@Environment(AppModel.self) private var model

	func body(content: Content) -> some View {
		content.task(id: networkIds) {
			for id in networkIds { await model.catalog.loadNotes(ofNetwork: id) }
		}
	}
}

struct NotesView: View {
	let networkIds: [Int]
	@Environment(AppModel.self) private var model

	var body: some View {
		let annotated = model.catalog.annotated(networkIds)
		HalfSheet(title: "Notes du réseau") {
			List(annotated, id: \.self) { id in
				// À un arrêt desservi par plusieurs réseaux, il faut dire duquel on parle.
				if annotated.count > 1 {
					Section(title: model.catalog.network(id)?.name ?? "") { rows(of: id) }
				} else {
					rows(of: id)
				}
			}
		}
	}

	private func rows(of networkId: Int) -> some View {
		ForEach(model.catalog.notes[networkId] ?? []) { note in
			VStack(alignment: .leading, spacing: 6) {
				Text(note.title).font(.achemine(.headline, bold: true))
				if let content = note.content { RichText(html: content) }
			}
		}
	}
}

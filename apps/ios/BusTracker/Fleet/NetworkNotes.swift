import SwiftUI

/// Ouvre les notes de ces réseaux ; absent s'ils n'en ont aucune. L'écran qui le montre les charge avec `loadingNotes`.
struct NotesButton<Content: View>: View {
	let networkIds: [Int]
	@ViewBuilder let label: Content
	@Environment(AppModel.self) private var model
	@State private var isPresented = false

	var body: some View {
		if networkIds.contains(where: { model.catalog.notes[$0]?.isEmpty == false }) {
			Button { isPresented = true } label: { label }
				.buttonStyle(.plain)
				.accessibilityLabel("Notes du réseau")
				.sheet(isPresented: $isPresented) { NotesView(networkIds: networkIds) }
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
		let annotated = networkIds.filter { model.catalog.notes[$0]?.isEmpty == false }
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

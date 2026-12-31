import SwiftUI

struct VoitureChip: View {
	let number: String?
	@Environment(AppModel.self) private var model
	@State private var isExpanded = false

	var body: some View {
		if model.settings.showVoitureNumber, let number { chip(number) }
	}

	private func chip(_ number: String) -> some View {
		Button { withAnimation(.snappy) { isExpanded.toggle() } } label: {
			HStack(spacing: 4) {
				if isExpanded { Text("Voiture").font(.achemine(.caption, bold: true)).transition(.opacity) }
				Text(number).font(.caption.monospaced().bold())
			}
			.lineLimit(1)
			.fixedSize()
			.padding(.horizontal, 6)
			.frame(height: 20)
			.background(.primary.opacity(0.18), in: .rect(cornerRadius: 6))
			.contentShape(.rect.inset(by: -8))
		}
		.buttonStyle(.plain)
		.accessibilityLabel("Voiture \(number)")
	}
}

import SwiftUI

/// Service du véhicule sur la journée. Son numéro ressemble à d'autres : le toucher dit ce que c'est.
struct VoitureChip: View {
	let number: String
	@State private var isExpanded = false

	var body: some View {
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

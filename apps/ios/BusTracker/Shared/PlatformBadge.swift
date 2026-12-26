import SwiftUI

struct PlatformBadge: View {
	let code: String

	var body: some View {
		Text(code)
			.font(.achemine(.caption, bold: true))
			.padding(.horizontal, 5)
			.frame(minWidth: 18, minHeight: 18)
			.foregroundStyle(Color.systemBackground)
			// `.primary` prendrait la translucidité d'une feuille en verre, et la pastille s'y grise.
			.background(Color.label.opacity(0.85), in: .rect(cornerRadius: 4))
			.accessibilityLabel("Quai \(code)")
	}
}

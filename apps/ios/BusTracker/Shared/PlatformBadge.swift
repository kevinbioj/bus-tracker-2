import SwiftUI

struct PlatformBadge: View {
	#if os(watchOS)
	// Couleurs du système qu'UIKit ne nomme pas sur la montre.
	private static let foreground = Color.black
	private static let background = Color.white
	#else
	private static let foreground = Color(.systemBackground)
	/// `.primary` prendrait la translucidité d'une feuille en verre, et la pastille s'y grise.
	private static let background = Color(.label)
	#endif

	let code: String

	var body: some View {
		Text(code)
			.font(.achemine(.caption, bold: true))
			.padding(.horizontal, 5)
			.frame(minWidth: 18, minHeight: 18)
			.foregroundStyle(Self.foreground)
			.background(Self.background.opacity(0.85), in: .rect(cornerRadius: 4))
			.accessibilityLabel("Quai \(code)")
	}
}

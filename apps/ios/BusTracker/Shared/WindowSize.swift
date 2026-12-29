import SwiftUI

extension View {
	/// À poser sur chaque écran : la marge ne traverse pas un `NavigationStack`.
	func readableWidth() -> some View { modifier(ReadableWidth()) }
}

extension EnvironmentValues {
	/// Vrai quand le système range ses barres sur un côté de l'écran, comme sur l'iPhone Duo.
	var hasVerticalBar: Bool { if #available(iOS 27.1, *) { toolbarVerticalEdge != nil } else { false } }
}

private struct ReadableWidth: ViewModifier {
	/// Marges propres aux listes comprises. macOS réduit l'app à 77 % : la largeur de l'iPad y paraîtrait étriquée.
	private static let maximum: CGFloat = ProcessInfo.processInfo.isiOSAppOnMac ? 1240 : 800
	/// Plus petite, une marge décalerait les rangées sans leurs en-têtes, auxquels iOS ne l'applique pas.
	private static let smallestMargin: CGFloat = 32
	@State private var margin: CGFloat = 0

	func body(content: Content) -> some View {
		content
			// `contentMargins` remplacerait la zone sûre, et la liste passerait sous une barre d'onglets verticale.
			.safeAreaPadding(.horizontal, margin)
			.onGeometryChange(for: CGFloat.self) { ($0.size.width - Self.maximum) / 2 } action: { margin = $0 < Self.smallestMargin ? 0 : $0 }
	}
}

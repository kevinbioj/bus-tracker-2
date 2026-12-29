import SwiftUI

struct InfoSheet: Identifiable {
	let id = UUID()
	fileprivate let content: AnyView

	init(@ViewBuilder content: () -> some View) { self.content = AnyView(content()) }
}

extension EnvironmentValues {
	@Entry fileprivate(set) var infoSheet: Binding<InfoSheet?> = .constant(nil)
}

extension View {
	/// À poser sur l'écran. Rattachée à une ligne de liste, la feuille mêlerait un instant son bouton de fermeture à la barre de
	/// l'écran, dont le titre ferait un écart.
	func presentingInfoSheets() -> some View { modifier(InfoSheetPresenter()) }
}

private struct InfoSheetPresenter: ViewModifier {
	@State private var presented: InfoSheet?

	func body(content: Content) -> some View {
		content.environment(\.infoSheet, $presented).appSheet(item: $presented) { $0.content }
	}
}

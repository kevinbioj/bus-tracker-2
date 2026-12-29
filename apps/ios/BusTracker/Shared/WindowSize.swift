import SwiftUI

extension View {
	/// Dans une grande fenêtre, garde les listes à une largeur lisible, au milieu.
	/// À poser sur chaque écran : la marge ne traverse pas un `NavigationStack`.
	func readableWidth() -> some View { modifier(ReadableWidth()) }

	/// À poser sur le contenu d'une feuille. Sur Mac, UIKit y désactive le geste qui la tire : seul un clic sur sa poignée
	/// la ferait changer de hauteur.
	@ViewBuilder func draggableSheetOnMac() -> some View {
		if ProcessInfo.processInfo.isiOSAppOnMac { background { SheetDragEnabler() } } else { self }
	}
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

private struct SheetDragEnabler: UIViewRepresentable {
	func makeUIView(context _: Context) -> UIView { Probe() }
	func updateUIView(_: UIView, context _: Context) {}

	private final class Probe: UIView {
		private var observations: [NSKeyValueObservation] = []

		override func didMoveToWindow() {
			super.didMoveToWindow()
			observations = []
			guard window != nil else { return }
			for ancestor in sequence(first: self as UIView, next: \.superview) where !(ancestor is UIWindow) {
				for case let pan as UIPanGestureRecognizer in ancestor.gestureRecognizers ?? [] where !pan.isEnabled {
					pan.isEnabled = true
					// UIKit peut le désactiver de nouveau, par exemple quand la feuille change de hauteur.
					observations.append(pan.observe(\.isEnabled, options: .new) { pan, change in
						if change.newValue == false { MainActor.assumeIsolated { pan.isEnabled = true } }
					})
				}
			}
		}
	}
}

import SwiftUI

extension View {
	/// Dans une grande fenêtre, garde les listes à une largeur lisible, au milieu.
	func readableWidth() -> some View { modifier(ReadableWidth()) }

	/// À poser sur le contenu d'une feuille. Sur Mac, UIKit y désactive le geste qui la tire : seul un clic sur sa poignée
	/// la ferait changer de hauteur.
	@ViewBuilder func draggableSheetOnMac() -> some View {
		if ProcessInfo.processInfo.isiOSAppOnMac { background { SheetDragEnabler() } } else { self }
	}
}

private struct ReadableWidth: ViewModifier {
	private static let maximum: CGFloat = 760
	@State private var margin: CGFloat = 0

	func body(content: Content) -> some View {
		content
			// Une marge nulle retirerait aussi celle que les listes ont d'elles-mêmes.
			.contentMargins(.horizontal, margin > 0 ? margin : nil, for: .scrollContent)
			.onGeometryChange(for: CGFloat.self) { max(0, ($0.size.width - Self.maximum) / 2) } action: { margin = $0 }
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

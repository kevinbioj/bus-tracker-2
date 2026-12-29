import SwiftUI

extension View {
	/// Remplace `sheet(item:)`. Sur Mac, une feuille n'hérite pas toujours de l'environnement, et UIKit y désactive le geste qui
	/// la tire : seul un clic sur sa poignée la ferait changer de hauteur.
	func appSheet<Item: Identifiable>(
		item: Binding<Item?>, onDismiss: (() -> Void)? = nil, @ViewBuilder content: @escaping (Item) -> some View
	) -> some View {
		modifier(AppSheet(item: item, onDismiss: onDismiss, sheet: content))
	}
}

private struct AppSheet<Item: Identifiable, Sheet: View>: ViewModifier {
	@Binding var item: Item?
	let onDismiss: (() -> Void)?
	@ViewBuilder let sheet: (Item) -> Sheet
	@Environment(AppModel.self) private var model

	func body(content: Content) -> some View {
		content.sheet(item: $item, onDismiss: onDismiss) { item in
			sheet(item).environment(model).background { if ProcessInfo.processInfo.isiOSAppOnMac { SheetDragEnabler() } }
		}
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

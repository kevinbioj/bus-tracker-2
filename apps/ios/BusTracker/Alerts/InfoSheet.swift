import SwiftUI

enum InfoSheet: Identifiable {
	case alerts(title: String, [ServiceAlert])
	case notes(networkIds: [Int])

	var id: String {
		switch self {
		case .alerts: "alerts"
		case .notes: "notes"
		}
	}
}

extension EnvironmentValues {
	@Entry fileprivate(set) var infoSheet: Binding<InfoSheet?> = .constant(nil)
}

extension View {
	/// À poser sur l'écran, où `AlertsButton` et `NotesButton` ouvrent leur feuille. Rattachée à une ligne de liste, elle
	/// mêlerait un instant son bouton de fermeture à la barre de l'écran, dont le titre ferait un écart.
	func presentingInfoSheets() -> some View { modifier(InfoSheetPresenter()) }
}

private struct InfoSheetPresenter: ViewModifier {
	@Environment(AppModel.self) private var model
	@State private var presented: InfoSheet?

	func body(content: Content) -> some View {
		content
			.environment(\.infoSheet, $presented)
			.sheet(item: $presented) { sheet in
				Group {
					switch sheet {
					case .alerts(let title, let alerts): AlertsView(title: title, alerts: alerts)
					case .notes(let networkIds): NotesView(networkIds: networkIds)
					}
				}
				// Sur Mac, une feuille ouverte par-dessus une autre n'hérite pas de l'environnement.
				.environment(model)
			}
	}
}

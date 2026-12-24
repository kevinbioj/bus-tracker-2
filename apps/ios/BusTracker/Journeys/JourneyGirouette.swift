import SwiftUI

/// Girouette d'une course, posée par la feuille au-dessus de la barre de navigation, qui en prend le noir et la prolonge.
struct JourneyGirouette: View {
	struct Content {
		let journeyId: String
		let girouette: Girouette
	}

	let content: Content

	var body: some View {
		// D'un véhicule à l'autre, seul l'afficheur change : le fond, lui, reste noir pendant le fondu.
		ZStack { GirouetteView(girouette: content.girouette).id(content.journeyId).transition(.opacity) }
			.padding(.horizontal, 16)
			.padding(.top, 20)
			// Déborde d'un point sur la barre : un arrondi de pixel laisserait un filet clair entre les deux.
			.background(Color.girouettePane.padding(.bottom, -1).ignoresSafeArea())
	}
}

extension AppModel {
	func hasGirouette(_ journeyId: String) -> Bool { live.journeys[journeyId]?.details.isUnavailable != true }

	/// Éteinte tant que la course n'est pas chargée, pour que rien ne se décale.
	func girouette(for route: Route?) -> JourneyGirouette.Content? {
		guard let id = route?.journeyId, hasGirouette(id) else { return nil }
		let journey = live.journeys[id]?.details.value
		return .init(journeyId: id, girouette: journey.map { $0.girouette(line: catalog.line($0.lineId)) } ?? .off)
	}
}

extension View {
	func girouetteToolbar(_ hasGirouette: Bool) -> some View {
		toolbarBackground(Color.girouettePane, for: .navigationBar)
			.toolbarBackgroundVisibility(hasGirouette ? .visible : .automatic, for: .navigationBar)
			.toolbarColorScheme(hasGirouette ? .dark : nil, for: .navigationBar)
	}
}

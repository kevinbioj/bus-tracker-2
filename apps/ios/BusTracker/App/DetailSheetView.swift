import SwiftUI

struct DetailSheetView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		@Bindable var model = model
		let girouette = displayedGirouette
		VStack(spacing: 0) {
			// Fronton de la fiche : la barre de navigation, juste dessous, prend le même noir et la prolonge.
			if let girouette {
				// D'un véhicule à l'autre, seul l'afficheur change : le fond, lui, reste noir pendant le fondu.
				ZStack { GirouetteView(girouette: girouette.value).id(girouette.journeyId).transition(.opacity) }
					.padding(.horizontal, 16)
					.padding(.top, 20)
					// Déborde d'un point sur la barre : un arrondi de pixel laisserait un filet clair entre les deux.
					.background(Color.girouettePane.padding(.bottom, -1).ignoresSafeArea())
					.zIndex(1)
					.transition(.opacity)
			}
			NavigationStack(path: $model.sheet.path) {
				Group {
					if let root = model.sheet.root { screen(root).id(root) }
				}
				.navigationDestination(for: Route.self) { screen($0) }
			}
		}
		.animation(.smooth(duration: 0.25), value: girouette?.journeyId)
		.presentationDetents([DetailSheet.compact, .medium, .large], selection: $model.sheet.detent)
		.presentationBackgroundInteraction(.enabled(upThrough: .medium))
		.presentationDragIndicator(.visible)
	}

	private func screen(_ route: Route) -> some View {
		RouteView(route: route)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar { ToolbarItem(placement: .topBarTrailing) { CloseButton { model.closeSheet() } } }
	}

	/// Celle de la course à l'écran, éteinte tant qu'elle n'est pas chargée pour que rien ne se décale.
	private var displayedGirouette: (journeyId: String, value: Girouette)? {
		guard case .journey(let id) = model.sheet.top else { return nil }
		let state = model.live.journeys[id] ?? .init()
		guard state.showsGirouette else { return nil }
		return (id, state.details.value.map { $0.girouette(line: model.catalog.line($0.lineId)) } ?? .off)
	}
}

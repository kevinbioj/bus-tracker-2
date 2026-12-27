import SwiftUI

struct DetailSheetView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		@Bindable var model = model
		let girouette = model.girouette(for: model.sheet.top)
		let path = model.sheetPath
		VStack(spacing: 0) {
			if let girouette { JourneyGirouette(content: girouette).zIndex(1).transition(.opacity) }
			// Superposées, l'ancienne pile et la nouvelle ne se partagent pas la hauteur pendant le fondu.
			ZStack {
				// Chemin figé : la pile remplacée se viderait sinon sous les yeux pendant son fondu.
				NavigationStack(path: .init(get: { path }, set: { model.sheetPath = $0 })) {
					Group {
						if let root = model.sheet.root { screen(root).id(root) }
					}
					.navigationDestination(for: Route.self) { screen($0) }
				}
				.id(model.sheet.stackId)
				.transition(.opacity)
			}
		}
		.animation(.smooth(duration: 0.25), value: girouette?.journeyId)
		.animation(.smooth(duration: 0.25), value: model.sheet.stackId)
		.presentationDetents([DetailSheet.compact, .medium, .large], selection: $model.sheet.detent)
		.presentationBackgroundInteraction(.enabled(upThrough: .medium))
		.presentationDragIndicator(.visible)
	}

	private func screen(_ route: Route) -> some View {
		RouteView(route: route)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar { ToolbarItem(placement: .topBarTrailing) { CloseButton { model.closeSheet() } } }
	}
}

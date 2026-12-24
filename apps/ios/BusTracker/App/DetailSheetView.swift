import SwiftUI

struct DetailSheetView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		@Bindable var model = model
		let girouette = model.girouette(for: model.sheet.top)
		VStack(spacing: 0) {
			if let girouette { JourneyGirouette(content: girouette).zIndex(1).transition(.opacity) }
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
}

import SwiftUI

struct DetailSheetView: View {
	@Environment(AppModel.self) private var model
	@State private var girouetteHeight: CGFloat = 0

	var body: some View {
		@Bindable var model = model
		let girouette = model.girouette(for: model.sheet.top)
		let path = model.sheetPath
		GirouetteLayout {
			if let girouette {
				JourneyGirouette(content: girouette)
					.onGeometryChange(for: CGFloat.self, of: \.size.height) { girouetteHeight = $0 }
					.zIndex(1)
					// La barre perd son noir dès qu'un autre écran arrive : un fondu laisserait la girouette seule par-dessus lui.
					.transition(.asymmetric(insertion: .opacity, removal: .identity))
			}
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
		.ignoresSafeArea(.container, edges: .bottom)
		.animation(.smooth(duration: 0.25), value: girouette?.journeyId)
		.animation(.smooth(duration: 0.25), value: model.sheet.stackId)
		.presentationDetents([DetailSheet.compact, .medium, .large], selection: $model.sheet.detent)
		.presentationBackgroundInteraction(.enabled(upThrough: .medium))
		.presentationDragIndicator(.visible)
	}

	private func screen(_ route: Route) -> some View {
		RouteView(route: route)
			// Ce dont la girouette fait dépasser la pile, même une fois l'écran recouvert : son contenu ne bouge pas.
			.safeAreaPadding(.bottom, route.journeyId.map(model.hasGirouette) == true ? girouetteHeight : 0)
			.navigationBarTitleDisplayMode(.inline)
			.toolbar { ToolbarItem(placement: .topBarTrailing) { CloseButton { model.closeSheet() } } }
	}
}

/// La girouette décale la pile sans la raccourcir, quitte à ce que le bas de celle-ci dépasse de la feuille. Un écran empilé
/// garde jusqu'à la fin de son entrée la hauteur que la pile avait au départ : plus courte, elle laisserait un vide sous lui.
private struct GirouetteLayout: Layout {
	func sizeThatFits(proposal: ProposedViewSize, subviews _: Subviews, cache _: inout ()) -> CGSize {
		proposal.replacingUnspecifiedDimensions()
	}

	func placeSubviews(in bounds: CGRect, proposal _: ProposedViewSize, subviews: Subviews, cache _: inout ()) {
		var top = bounds.minY
		for girouette in subviews.dropLast() {
			let proposal = ProposedViewSize(width: bounds.width, height: nil)
			girouette.place(at: .init(x: bounds.minX, y: top), proposal: proposal)
			top += girouette.sizeThatFits(proposal).height
		}
		subviews.last?.place(at: .init(x: bounds.minX, y: top), proposal: .init(bounds.size))
	}
}

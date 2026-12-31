import SwiftUI

struct DetailSheetView: View {
	@Environment(AppModel.self) private var model
	@State private var height: CGFloat = 0
	@State private var girouetteHeight: CGFloat = 0

	private var minimumStackHeight: CGFloat { model.isDocked ? 0 : model.windowHeight }

	/// La barre verticale est au-dessus de la feuille, sauf déployée en grand : la caméra et l'heure masqueraient alors la destination.
	private var girouetteOverhang: CGFloat { model.sheet.detent == .large ? 0 : model.sheetTrailingInset }

	var body: some View {
		@Bindable var model = model
		let girouette = model.girouette(for: model.sheet.top)
		let path = model.sheet.path
		SheetLayout(minimumStackHeight: minimumStackHeight) {
			if let girouette {
				JourneyGirouette(content: girouette)
					.padding(.trailing, -girouetteOverhang)
					.animation(.smooth(duration: 0.25), value: girouetteOverhang)
					.onGeometryChange(for: CGFloat.self, of: \.size.height) { girouetteHeight = $0 }
					.zIndex(1)
					// La barre perd son noir dès qu'un autre écran arrive : un fondu laisserait la girouette seule par-dessus lui.
					.transition(.asymmetric(insertion: .opacity, removal: .identity))
			}
			// Superposées, l'ancienne pile et la nouvelle ne se partagent pas la hauteur pendant le fondu.
			ZStack {
				// Chemin figé : la pile remplacée se viderait sinon sous les yeux pendant son fondu.
				NavigationStack(path: .init(get: { path }, set: { model.sheet.replacePath(with: $0) })) {
					Group {
						if let root = model.sheet.root { screen(root).id(root) }
					}
					.navigationDestination(for: SheetRoute.self) {
						// Le fond du système reste translucide pendant que la feuille se replie : l'écran recouvert se lirait au travers.
						screen($0).background(Color(.systemBackground))
					}
				}
				.id(model.sheet.stackId)
				.transition(.opacity)
			}
		}
		.onGeometryChange(for: CGFloat.self, of: \.size.height) { height = $0 }
		.onGeometryChange(for: CGFloat.self, of: \.safeAreaInsets.trailing) { model.sheetTrailingInset = $0 }
		.ignoresSafeArea(.container, edges: .bottom)
		.animation(.smooth(duration: 0.25), value: girouette?.route)
		.animation(.smooth(duration: 0.25), value: model.sheet.stackId)
		.presentationDetents([DetailSheet.compact, .medium, .large], selection: $model.sheet.detent)
		.presentationBackgroundInteraction(.enabled(upThrough: .medium))
		.presentationDragIndicator(.visible)
	}

	private func screen(_ route: SheetRoute) -> some View {
		SheetScreen(route: route)
			.safeAreaPadding(.bottom, overflow(of: route))
			.navigationBarTitleDisplayMode(.inline)
			.toolbar { ToolbarItem(placement: .topBarTrailing) { CloseButton { model.sheet.close() } } }
	}

	/// La girouette compte même une fois sa course recouverte, qui bougerait sinon.
	private func overflow(of route: SheetRoute) -> CGFloat {
		max(0, minimumStackHeight - height) + (model.hasGirouette(route) ? girouetteHeight : 0)
	}
}

private struct SheetScreen: View {
	let route: SheetRoute

	var body: some View {
		Group {
			switch route {
			case .journey(let id): JourneyView(id: id)
			case .stop(let ref): StopView(ref: ref)
			case .nearby: NearbyView()
			case .liveLines: LiveLinesView()
			case .scheduledJourney(let journey): ScheduledJourneyView(journey: journey)
			}
		}
		.readableWidth()
		.presentingInfoSheets()
	}
}

/// Un écran empilé garde jusqu'à la fin de son entrée la hauteur que la pile avait au départ : plus courte, elle laisserait un
/// vide sous lui. Celle-ci ne dépend donc ni de la girouette ni de la feuille, quitte à en dépasser.
private struct SheetLayout: Layout {
	let minimumStackHeight: CGFloat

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
		subviews.last?.place(at: .init(x: bounds.minX, y: top), proposal: .init(width: bounds.width, height: max(bounds.height, minimumStackHeight)))
	}
}

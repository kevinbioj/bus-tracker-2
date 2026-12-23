import SwiftUI

struct MapScreen: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		let isSheetOpen = model.sheet.root != nil
		MapCanvas(controller: model.map)
			.ignoresSafeArea()
			.overlay(alignment: .top) { ConnectionBanner().padding(.top, 6) }
			.overlay(alignment: .bottomTrailing) {
				controls
					.padding(.trailing, 14)
					.padding(.bottom, isSheetOpen ? DetailSheet.compactHeight + 12 : 14)
					.opacity(!isSheetOpen || model.sheet.isCompact ? 1 : 0)
					.animation(.smooth, value: isSheetOpen)
					.animation(.smooth, value: model.sheet.detent)
			}
			.toolbarVisibility(isSheetOpen ? .hidden : .automatic, for: .tabBar)
			.sensoryFeedback(.impact(weight: .light), trigger: model.map.tracking)
	}

	/// À portée du pouce, au-dessus de la barre d'onglets ou de la feuille repliée.
	private var controls: some View {
		GlassEffectContainer(spacing: 10) {
			VStack(spacing: 10) {
				MapButton(title: "Affichage", symbol: "square.3.layers.3d") { model.chooseDisplayOptions() }
				MapButton(title: "Filtrer", symbol: "line.3.horizontal.decrease") { model.pickFilter() }
				MapButton(title: "Départs à proximité", symbol: "signpost.right.fill") { model.openSheet(.nearby) }
				MapButton(title: "Ma position", symbol: trackingSymbol) {
					if model.location.isAuthorized { model.map.cycleTracking() } else { Task { await model.locate() } }
				}
			}
		}
	}

	private var trackingSymbol: String {
		switch model.map.tracking {
		case .follow: "location.fill"
		case .followWithHeading: "location.north.line.fill"
		default: "location"
		}
	}
}

private struct MapButton: View {
	let title: String
	let symbol: String
	let action: () -> Void

	var body: some View {
		Button(title, systemImage: symbol, action: action)
			.labelStyle(.iconOnly)
			.font(.system(size: 18, weight: .medium))
			.contentTransition(.symbolEffect(.replace))
			.frame(width: 46, height: 46)
			.contentShape(.circle)
			.glassEffect(.regular.interactive(), in: .circle)
			.buttonStyle(.plain)
	}
}

/// Ne se montre que si la connexion tarde : une reconnexion rapide n'intéresse personne.
private struct ConnectionBanner: View {
	@Environment(AppModel.self) private var model
	@State private var isVisible = false

	var body: some View {
		Group {
			if isVisible {
				Label(
					model.realtime.status == .incompatible ? "Mettez l'app à jour" : "Reconnexion…",
					systemImage: "antenna.radiowaves.left.and.right.slash"
				)
				.font(.footnote.weight(.semibold))
				.padding(.horizontal, 14)
				.padding(.vertical, 8)
				.glassEffect()
			}
		}
		.task(id: model.realtime.status) {
			if model.realtime.status != .open { try? await Task.sleep(for: .seconds(3)) }
			if !Task.isCancelled { withAnimation { isVisible = model.realtime.status != .open } }
		}
	}
}

import SwiftUI

struct MapScreen: View {
	private static let controlMargin: CGFloat = 14
	@Environment(AppModel.self) private var model

	var body: some View {
		let isSheetOpen = model.sheet.root != nil && !model.isDocked
		MapCanvas(controller: model.map)
			.ignoresSafeArea()
			.overlay { if model.sheet.isNearbyAroundMap { NearbyMark().transition(.opacity) } }
			.animation(.smooth(duration: 0.2), value: model.sheet.isNearbyAroundMap)
			// L'accessoire de la barre d'onglets s'étirerait sur toute la largeur.
			.overlay(alignment: .bottom) {
				if model.isDocked, model.filter != nil {
					FilterAccessory()
						.frame(maxWidth: 420, minHeight: DetailSheet.dockedFilterHeight)
						.glassEffect(.regular, in: .capsule)
						.padding(.leading, model.covered(of: .zero).left)
						.padding(.trailing, MapButton.size + 2 * Self.controlMargin)
						.padding(.bottom, DetailSheet.dockedFilterMargin)
						.transition(.opacity)
				}
			}
			.overlay(alignment: .top) { ConnectionBanner().padding(.top, 6) }
			.overlay(alignment: .bottomTrailing) {
				controls
					.padding(.trailing, Self.controlMargin)
					.padding(.bottom, isSheetOpen ? DetailSheet.compactHeight + 12 : Self.controlMargin)
					.opacity((!isSheetOpen || model.sheet.isCompact) && !model.sheet.isFollowing ? 1 : 0)
					.animation(.smooth, value: isSheetOpen)
					.animation(.smooth, value: model.sheet.detent)
					.animation(.smooth, value: model.sheet.isFollowing)
			}
			.toolbarVisibility(isSheetOpen ? .hidden : .automatic, for: .tabBar)
			.sensoryFeedback(.impact(weight: .light), trigger: model.map.tracking)
	}

	private var controls: some View {
		GlassEffectContainer(spacing: 10) {
			VStack(spacing: 10) {
				MapButton(title: "Affichage", symbol: "square.3.layers.3d") { model.tool = .displayOptions }
				MapButton(title: "Filtrer", symbol: "line.3.horizontal.decrease") { model.tool = .filter }
				MapButton(title: "Départs à proximité", symbol: "signpost.right.fill") { model.openSheet(.nearby) }
				MapButton(title: "Ma position", symbol: trackingSymbol) { Task { await model.locate() } }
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
	static let size: CGFloat = 46

	let title: String
	let symbol: String
	let action: () -> Void

	var body: some View {
		Button(title, systemImage: symbol, action: action)
			.labelStyle(.iconOnly)
			.font(.system(size: 18, weight: .medium))
			.contentTransition(.symbolEffect(.replace))
			.frame(width: Self.size, height: Self.size)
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
				.font(.achemine(.footnote, bold: true))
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

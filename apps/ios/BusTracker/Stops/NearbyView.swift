import SwiftUI

struct NearbyView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		List {
			switch model.live.nearby {
			case .loaded(let departures):
				if departures.isEmpty {
					EmptyRow("Aucun départ atteignable à pied dans les deux prochaines heures.").font(.achemine(.subheadline))
				}
				DepartureRows(departures: departures)
			case .unavailable:
				EmptyRow("Les départs à proximité sont indisponibles.").font(.achemine(.subheadline))
			case .loading:
				ProgressView("Recherche des départs à proximité…").frame(maxWidth: .infinity).listRowSeparator(.hidden)
			}
		}
		.listStyle(.plain)
		// Après une course, dont la girouette teinte la barre, un titre ordinaire reprendrait la police du système.
		.navigationTitle("Départs à proximité", subtitle: "")
		.toolbar {
			ToolbarItem(placement: .topBarLeading) {
				Button("Autour de moi", systemImage: model.sheet.nearbyOrigin?.followsMap == true ? "location" : "location.fill") {
					Task { await model.searchNearby() }
				}
			}
		}
		// L'écran réapparaît quand on revient d'une course empilée : sa recherche est alors déjà faite.
		.task { if model.sheet.nearbyOrigin == nil { await model.searchNearby() } else { model.recenterNearby() } }
		.onChange(of: model.sheet.isCompact) { model.recenterNearby() }
	}
}

/// Repère de la version web : l'endroit d'où partent les départs à proximité.
struct NearbyMark: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		GeometryReader { geometry in
			Circle()
				.fill(Color(hex: model.map.isDark ? "D4D4D4" : "737373").opacity(0.8))
				.frame(width: 6, height: 6)
				.position(geometry.size.middle(within: model.covered(of: geometry.size)))
		}
		// Une barre verticale décale aussi le milieu de la carte.
		.ignoresSafeArea(edges: .vertical)
		.animation(.smooth, value: model.sheet.isCompact)
		.allowsHitTesting(false)
		.accessibilityHidden(true)
	}
}

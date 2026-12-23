import SwiftUI

struct NearbyView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		let isAroundMapCenter = if case .map = model.sheet.nearbyOrigin { true } else { false }
		List {
			switch model.live.nearby {
			case .loaded(let departures):
				if departures.isEmpty {
					Text("Aucun départ atteignable à pied dans les deux prochaines heures.").font(.subheadline).foregroundStyle(.secondary)
				}
				DepartureRows(departures: departures)
			case .unavailable:
				Text("Les départs à proximité sont indisponibles.").font(.subheadline).foregroundStyle(.secondary)
			case .loading:
				ProgressView("Recherche des départs à proximité…").frame(maxWidth: .infinity).listRowSeparator(.hidden)
			}
		}
		.listStyle(.plain)
		.navigationTitle("Départs à proximité")
		.navigationSubtitle(isAroundMapCenter ? "Autour du centre de la carte" : "Autour de moi")
		.toolbar {
			ToolbarItem(placement: .topBarLeading) {
				Menu("Point de départ", systemImage: "scope") {
					Button("Autour de moi", systemImage: "location") { Task { await model.searchNearby(aroundUser: true) } }
					Button("Autour du centre de la carte", systemImage: "plus.viewfinder") {
						Task { await model.searchNearby(aroundUser: false) }
					}
				}
			}
		}
		// L'écran réapparaît quand on revient d'une course empilée : sa recherche est alors déjà faite.
		.task { if model.sheet.nearbyOrigin == nil { await model.searchNearby(aroundUser: true) } }
	}
}

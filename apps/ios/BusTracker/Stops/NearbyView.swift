import SwiftUI

struct NearbyView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		let isAroundMap = if case .map = model.sheet.nearbyOrigin { true } else { false }
		List {
			switch model.live.nearby {
			case .loaded(let departures):
				if departures.isEmpty {
					Text("Aucun départ atteignable à pied dans les deux prochaines heures.").font(.achemine(.subheadline)).foregroundStyle(.secondary)
				}
				DepartureRows(departures: departures)
			case .unavailable:
				Text("Les départs à proximité sont indisponibles.").font(.achemine(.subheadline)).foregroundStyle(.secondary)
			case .loading:
				ProgressView("Recherche des départs à proximité…").frame(maxWidth: .infinity).listRowSeparator(.hidden)
			}
		}
		.listStyle(.plain)
		.navigationTitle("Départs à proximité")
		.toolbar {
			ToolbarItem(placement: .topBarLeading) {
				Button("Autour de moi", systemImage: isAroundMap ? "location" : "location.fill") {
					Task { await model.searchNearby() }
				}
			}
		}
		// L'écran réapparaît quand on revient d'une course empilée : sa recherche est alors déjà faite.
		.task { if model.sheet.nearbyOrigin == nil { await model.searchNearby() } else { model.recenterNearby() } }
		.onChange(of: model.sheet.isCompact) { model.recenterNearby() }
	}
}

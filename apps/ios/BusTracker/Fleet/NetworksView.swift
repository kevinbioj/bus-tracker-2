import SwiftUI

extension AppModel {
	fileprivate var browsedNetworks: [Network] {
		displayedNetworks.filter { $0.hasVehiclesFeature || !settings.onlyNetworksWithHistory }
	}
}

struct NetworksView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		@Bindable var settings = model.settings
		let networks = model.browsedNetworks
		let (regions, others) = model.catalog.byRegion(networks)
		List {
			let favorites = networks.filter { model.isFavorite(.network($0.id)) }
			if !favorites.isEmpty {
				Section(title: "Réseaux favoris") { ForEach(favorites) { NetworkRow(network: $0) } }
			}
			if !networks.isEmpty {
				Section {
					ForEach(regions, id: \.region.id) { region, networks in
						NavigationLink(value: Route.region(region.id)) { RegionLabel(region: region, networks: networks) }
					}
				} header: {
					Text("Régions").sectionTitle()
				} footer: {
					Text(settings.onlyNetworksWithHistory
						? "Seuls les réseaux avec historique des véhicules sont affichés."
						: "Les réseaux sans historique des véhicules apparaissent en grisé.")
						.font(.achemine(.footnote))
				}
				if !others.isEmpty {
					Section(title: "Autres réseaux") { ForEach(others) { NetworkRow(network: $0) } }
				}
			}
		}
		.overlay {
			if model.catalog.failed {
				ContentUnavailableView {
					Label("Données indisponibles", systemImage: "wifi.slash")
				} actions: {
					Button("Réessayer") { Task { await model.catalog.load() } }.buttonStyle(.glassProminent)
				}
			} else if model.catalog.networks.isEmpty {
				ProgressView()
			}
		}
		.navigationTitle("Données")
		.refreshable { await model.catalog.load() }
		.toolbar {
			Menu("Réseaux à afficher", systemImage: "line.3.horizontal.decrease") {
				Picker("Réseaux à afficher", selection: $settings.onlyNetworksWithHistory) {
					Text("Réseaux avec historique").tag(true)
					Text("Tous les réseaux").tag(false)
				}
			}
		}
	}
}

struct RegionView: View {
	let id: Int
	@Environment(AppModel.self) private var model

	var body: some View {
		List(model.browsedNetworks.filter { $0.regionId == id }) { NetworkRow(network: $0) }
			.navigationTitle(model.catalog.region(id)?.name ?? "")
	}
}

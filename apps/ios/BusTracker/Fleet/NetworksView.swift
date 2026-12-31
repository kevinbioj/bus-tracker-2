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
		List {
			NetworkSections(
				networks: networks,
				regionsFooter: settings.onlyNetworksWithHistory
					? "Seuls les réseaux avec historique des véhicules sont affichés."
					: "Les réseaux sans historique des véhicules apparaissent en grisé.",
				link: DataRoute.region
			) { NetworkRow(network: $0) }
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
		RegionNetworks(id: id, networks: model.browsedNetworks) { NetworkRow(network: $0) }
	}
}

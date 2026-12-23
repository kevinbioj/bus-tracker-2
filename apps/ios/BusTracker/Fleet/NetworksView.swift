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
		let byRegion = Dictionary(grouping: networks, by: \.regionId)
		List {
			let favorites = networks.filter(model.isFavorite)
			if !favorites.isEmpty {
				Section(title: "Réseaux favoris") { ForEach(favorites) { NetworkRow(network: $0) } }
			}
			if !networks.isEmpty {
				Section {
					ForEach(model.catalog.regions.filter { byRegion[$0.id] != nil }) { region in
						NavigationLink(value: Route.region(region.id)) { regionRow(region, byRegion[region.id] ?? []) }
					}
				} header: {
					Text("Régions").sectionTitle()
				} footer: {
					Text(settings.onlyNetworksWithHistory
						? "Seuls les réseaux avec historique des véhicules sont affichés."
						: "Les réseaux sans historique des véhicules apparaissent en grisé.")
						.font(.achemine(.footnote))
				}
				if let others = byRegion[nil] {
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

	private func regionRow(_ region: Region, _ networks: [Network]) -> some View {
		HStack(spacing: 6) {
			VStack(alignment: .leading, spacing: 1) {
				Text(region.name).font(.achemine(.body, bold: true))
				Text(counted(networks.count, "réseau", "réseaux")).font(.achemine(.caption)).foregroundStyle(.secondary)
			}
			Spacer(minLength: 4)
			ForEach(networks.filter { $0.logoHref != nil }.uniqued(by: \.logoHref).prefix(3)) {
				NetworkLogo(network: $0).frame(width: 38, height: 26)
			}
		}
	}
}

struct RegionView: View {
	let id: Int
	@Environment(AppModel.self) private var model

	var body: some View {
		List(model.browsedNetworks.filter { $0.regionId == id }) { NetworkRow(network: $0) }
			.navigationTitle(model.catalog.regions.first { $0.id == id }?.name ?? "")
	}
}

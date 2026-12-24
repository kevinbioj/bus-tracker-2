import SwiftUI

struct FilterPicker: View {
	private enum Step: Hashable {
		case region(Int), network(Int)
	}

	@Environment(AppModel.self) private var model
	@State private var query = ""
	@State private var path: [Step] = []

	var body: some View {
		let networks = model.displayedNetworks
		let favorites = networks.filter(model.isFavorite)
		let favoriteLines = favoriteLines(in: networks)
		NavigationStack(path: $path) {
			List {
				if query.isEmpty {
					if !favoriteLines.isEmpty { Section(title: "Lignes favorites") { ForEach(favoriteLines, content: row) } }
					if !favorites.isEmpty { Section(title: "Réseaux favoris") { ForEach(favorites, content: row) } }
					regions(of: networks)
				} else {
					Section(title: "Résultats") { ForEach(networks.filter { $0.matches(query) }, content: row) }
				}
			}
			.searchable(text: $query, prompt: "Rechercher un réseau ou une ville")
			.navigationTitle("Filtrer la carte")
			.navigationBarTitleDisplayMode(.inline)
			.navigationDestination(for: Step.self) { step in
				switch step {
				case .region(let id): region(id)
				case .network(let id): LinePicker(networkId: id)
				}
			}
			.dismissButton()
		}
		.presentationDragIndicator(.visible)
		.onAppear {
			guard let networkId = model.filter?.networkId else { return }
			let region = model.catalog.region(model.catalog.network(networkId)?.regionId)
			path = [region.map { .region($0.id) }, .network(networkId)].compactMap { $0 }
		}
		.task { model.catalog.ensureLines(model.settings.favoriteLines) }
	}

	@ViewBuilder
	private func regions(of networks: [Network]) -> some View {
		let (regions, others) = model.catalog.byRegion(networks)
		if !regions.isEmpty {
			Section(title: "Régions") {
				ForEach(regions, id: \.region.id) { region, networks in
					NavigationLink(value: Step.region(region.id)) { RegionLabel(region: region, networks: networks) }
				}
			}
		}
		if !others.isEmpty { Section(title: "Autres réseaux") { ForEach(others, content: row) } }
	}

	private func region(_ id: Int) -> some View {
		List(model.displayedNetworks.filter { $0.regionId == id }, rowContent: row)
			.navigationTitle(model.catalog.region(id)?.name ?? "")
			.navigationBarTitleDisplayMode(.inline)
			.dismissButton()
	}

	private func favoriteLines(in networks: [Network]) -> [Line] {
		let lines = Dictionary(grouping: model.settings.favoriteLines.compactMap(model.catalog.line).filter(\.isActive), by: \.networkId)
		return networks.flatMap { (lines[$0.id] ?? []).inNetworkOrder() }
	}

	private func row(_ network: Network) -> some View {
		let isFavorite = model.isFavorite(network)
		return NavigationLink(value: Step.network(network.id)) {
			NetworkLabel(network: network, isFavorite: isFavorite)
		}
		.favoriteActions(isFavorite) { model.toggleFavorite(network) }
	}

	private func row(_ line: Line) -> some View {
		Button { model.setFilter(line) } label: {
			HStack(spacing: 12) {
				LineBadge(line: line, height: 30).frame(minWidth: 58, alignment: .leading)
				VStack(alignment: .leading, spacing: 1) {
					Text(line.label).font(.achemine(.subheadline, bold: true)).lineLimit(1)
					if let network = model.catalog.network(line.networkId) {
						Text(network.name).font(.achemine(.caption)).foregroundStyle(.secondary).lineLimit(1)
					}
				}
				Spacer(minLength: 0)
				FavoriteMark()
			}
			.contentShape(.rect)
		}
		.buttonStyle(.plain)
		.favoriteActions(true) { model.toggleFavorite(line) }
	}
}

private struct LinePicker: View {
	let networkId: Int
	@Environment(AppModel.self) private var model
	@State private var query = ""
	@State private var selection: Set<Int> = []

	var body: some View {
		let network = model.catalog.network(networkId)
		let lines = (network?.lines ?? []).filter { $0.isActive && $0.matches(query) }.inNetworkOrder()
		let favorites = query.isEmpty ? lines.filter(model.isFavorite) : []
		let others = query.isEmpty ? lines.filter { !model.isFavorite($0) } : lines
		let running = others.filter { $0.markerCount > 0 }
		let idle = others.filter { $0.markerCount == 0 }
		List {
			if network?.lines == nil { LoadingRow() }
			if !favorites.isEmpty { Section(title: "Lignes favorites") { ForEach(favorites, content: row) } }
			if !running.isEmpty { Section(title: "Lignes en service") { ForEach(running, content: row) } }
			if !idle.isEmpty { Section(title: "Aucun véhicule ne circule sur ces lignes") { ForEach(idle, content: row) } }
		}
		.searchable(text: $query, prompt: "Rechercher une ligne")
		.navigationTitle(network?.name ?? "")
		.navigationBarTitleDisplayMode(.inline)
		.safeAreaBar(edge: .bottom) {
			Button {
				model.setFilter(.init(networkId: networkId, lineIds: Array(selection)))
			} label: {
				Text(selection.isEmpty ? "Voir tout le réseau" : selection.count == 1 ? "Voir la ligne" : "Voir les \(selection.count) lignes")
					.font(.achemine(.headline, bold: true)).frame(maxWidth: .infinity, minHeight: 34)
			}
			.buttonStyle(.glassProminent)
			.tint(.branding)
			.padding(.horizontal, 20)
			.padding(.bottom, 8)
		}
		.task {
			if model.filter?.networkId == networkId { selection = Set(model.filter?.lineIds ?? []) }
			await model.catalog.loadNetwork(networkId, force: true)
		}
		.sensoryFeedback(.selection, trigger: selection)
	}

	private func row(_ line: Line) -> some View {
		let isSelected = selection.contains(line.id)
		let isFavorite = model.isFavorite(line)
		return Button {
			if isSelected { selection.remove(line.id) } else if selection.count < MapFilter.maximumLines { selection.insert(line.id) }
		} label: {
			HStack(spacing: 12) {
				LineBadge(line: line, height: 30).frame(minWidth: 52, alignment: .leading)
				VStack(alignment: .leading, spacing: 1) {
					Text(line.label).font(.achemine(.subheadline, bold: true)).lineLimit(1)
					if line.markerCount > 0 { Text(counted(line.markerCount, "véhicule", "véhicules")).font(.achemine(.caption)).foregroundStyle(.secondary) }
				}
				Spacer(minLength: 0)
				if isFavorite { FavoriteMark() }
				Image(systemName: isSelected ? "checkmark.circle.fill" : "circle").font(.title3).foregroundStyle(isSelected ? Color.accentColor : .secondary)
			}
			.contentShape(.rect)
		}
		.buttonStyle(.plain)
		.accessibilityAddTraits(isSelected ? .isSelected : [])
		.favoriteActions(isFavorite) { model.toggleFavorite(line) }
	}
}

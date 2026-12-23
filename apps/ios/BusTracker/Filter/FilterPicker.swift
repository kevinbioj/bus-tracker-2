import SwiftUI

struct FilterPicker: View {
	@Environment(AppModel.self) private var model
	@State private var query = ""
	@State private var path: [Int] = []

	var body: some View {
		let networks = model.displayedNetworks
		let favorites = networks.filter(model.isFavorite)
		NavigationStack(path: $path) {
			List {
				if query.isEmpty, !favorites.isEmpty { Section(title: "Réseaux favoris") { ForEach(favorites, content: row) } }
				Section(title: query.isEmpty ? "Tous les réseaux" : "Résultats") { ForEach(networks.filter { $0.matches(query) }, content: row) }
			}
			.searchable(text: $query, prompt: "Rechercher un réseau ou une ville")
			.navigationTitle("Filtrer la carte")
			.navigationBarTitleDisplayMode(.inline)
			.navigationDestination(for: Int.self) { LinePicker(networkId: $0) }
			.dismissButton()
		}
		.presentationDragIndicator(.visible)
		.onAppear { if let filter = model.filter { path = [filter.networkId] } }
	}

	private func row(_ network: Network) -> some View {
		NavigationLink(value: network.id) { NetworkLabel(network: network) }
	}
}

private struct LinePicker: View {
	/// Limite du protocole temps réel.
	private static let maximumLines = 50

	let networkId: Int
	@Environment(AppModel.self) private var model
	@State private var query = ""
	@State private var selection: Set<Int> = []

	var body: some View {
		let network = model.catalog.network(networkId)
		let lines = (network?.lines ?? []).filter { $0.isActive && $0.number.matches(query) }.inNetworkOrder()
		let running = lines.filter { $0.markerCount > 0 }
		let idle = lines.filter { $0.markerCount == 0 }
		List {
			if network?.lines == nil { ProgressView().frame(maxWidth: .infinity) }
			if !running.isEmpty { Section(title: "Lignes en service") { ForEach(running, content: row) } }
			if !idle.isEmpty { Section(title: "Aucun véhicule ne circule sur ces lignes") { ForEach(idle, content: row) } }
		}
		.searchable(text: $query, prompt: "Rechercher une ligne")
		.navigationTitle(network?.name ?? "")
		.navigationBarTitleDisplayMode(.inline)
		.safeAreaBar(edge: .bottom) {
			Button {
				model.setFilter(.init(networkId: networkId, lineIds: selection.sorted()))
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
		return Button {
			if isSelected { selection.remove(line.id) } else if selection.count < Self.maximumLines { selection.insert(line.id) }
		} label: {
			HStack(spacing: 12) {
				LineBadge(line: line, height: 30).frame(minWidth: 52, alignment: .leading)
				VStack(alignment: .leading, spacing: 1) {
					Text(line.label).font(.achemine(.subheadline, bold: true)).lineLimit(1)
					if line.markerCount > 0 { Text(counted(line.markerCount, "véhicule", "véhicules")).font(.achemine(.caption)).foregroundStyle(.secondary) }
				}
				Spacer(minLength: 0)
				Image(systemName: isSelected ? "checkmark.circle.fill" : "circle").font(.title3).foregroundStyle(isSelected ? Color.accentColor : .secondary)
			}
			.contentShape(.rect)
		}
		.buttonStyle(.plain)
		.accessibilityAddTraits(isSelected ? .isSelected : [])
	}
}

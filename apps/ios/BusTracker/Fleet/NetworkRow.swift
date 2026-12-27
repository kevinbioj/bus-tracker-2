import SwiftUI

struct NetworkRow: View {
	let network: Network
	@Environment(AppModel.self) private var model

	var body: some View {
		NavigationLink(value: Route.network(network.id)) {
			NetworkLabel(network: network).opacity(network.hasVehiclesFeature ? 1 : 0.6)
		}
		.favoriteSwipe(.network(network.id))
		.mapActions("Voir tout le réseau") { model.showAlone(networkId: network.id) } others: {
			FavoriteButton(favorite: .network(network.id))
		}
	}
}

struct LineRow: View {
	let line: Line
	@Environment(AppModel.self) private var model

	var body: some View {
		LineCard(line: line)
			.linked(to: .line(line.id))
			.cardRow()
			.mapActions("Voir sur la carte") { model.showAlone(line) } others: { EmptyView() }
	}
}

struct LineCard: View {
	let line: Line
	/// Parmi des lignes de plusieurs réseaux, le sien importe plus que ses véhicules en ligne.
	var showsNetwork = false
	@Environment(AppModel.self) private var model

	var body: some View {
		ColoredCard(line: line) {
			HStack(spacing: 12) {
				LineBadge(line: line, height: 38, maxWidth: 88).frame(minWidth: 52)
				VStack(alignment: .leading, spacing: 1) {
					Text(line.label).font(.achemine(.headline, bold: true)).lineLimit(1)
					Text(status).font(.achemine(.subheadline)).lineLimit(1)
				}
			}
		}
	}

	private var status: String {
		if showsNetwork, let network = model.catalog.network(line.networkId) { return network.name }
		return line.archivedLabel(in: model.catalog.timeZone(ofNetwork: line.networkId))
			?? counted(line.vehicleCount, "véhicule en ligne", "véhicules en ligne")
	}
}

extension View {
	fileprivate func mapActions(
		_ title: String, show: @escaping () -> Void, @ViewBuilder others: () -> some View
	) -> some View {
		let others = others()
		return swipeActions(edge: .trailing) { Button("Carte", systemImage: "map", action: show).tint(.branding) }
			.contextMenu {
				Button(title, systemImage: "map", action: show)
				others
			}
	}
}

import SwiftUI

struct NetworkRow: View {
	let network: Network
	@Environment(AppModel.self) private var model

	var body: some View {
		let isFavorite = model.isFavorite(network)
		let favoriteSymbol = isFavorite ? "star.slash" : "star"
		NavigationLink(value: Route.network(network.id)) {
			HStack(spacing: 12) {
				NetworkLabel(network: network)
				Spacer(minLength: 0)
				if isFavorite { Image(systemName: "star.fill").font(.caption).foregroundStyle(.yellow) }
			}
			.opacity(network.hasVehiclesFeature ? 1 : 0.6)
		}
		.swipeActions(edge: .leading) {
			Button("Favori", systemImage: favoriteSymbol) { model.toggleFavorite(network) }.tint(.yellow)
		}
		.mapActions("Voir tout le réseau") { model.showAlone(networkId: network.id) } others: {
			Button(isFavorite ? "Retirer des favoris" : "Mettre en favori", systemImage: favoriteSymbol) { model.toggleFavorite(network) }
		}
	}
}

struct LineRow: View {
	let line: Line
	@Environment(AppModel.self) private var model

	var body: some View {
		ColoredCard(line: line) {
			HStack(spacing: 12) {
				LineBadge(line: line, height: 38, maxWidth: 88).frame(minWidth: 52)
				VStack(alignment: .leading, spacing: 1) {
					Text(line.label).font(.achemine(.headline, bold: true)).lineLimit(1)
					Text(status).font(.achemine(.subheadline))
				}
			}
		}
		.linked(to: .line(line.id))
		.cardRow()
		.mapActions("Voir sur la carte") { model.showAlone(line) } others: { EmptyView() }
	}

	private var status: String {
		line.archivedLabel(in: model.catalog.timeZone(ofNetwork: line.networkId))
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

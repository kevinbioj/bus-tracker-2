import SwiftUI

struct FilterAccessory: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		let network = model.filteredNetwork
		let lines = model.filteredLines
		let networkIds = [network?.id].compactMap { $0 }
		HStack(spacing: 10) {
			Button { model.showOnMap(.liveLines) } label: {
				HStack(spacing: 10) {
					if model.filter?.selectsLines != true {
						NetworkLogo(network: network).frame(width: 40, height: 26)
					} else {
						ForEach(lines.prefix(3)) { LineBadge(line: $0, height: 26, maxWidth: 64) }
					}
					VStack(alignment: .leading, spacing: 0) {
						Text(lines.count > 1 ? "\(lines.count) lignes" : network?.name ?? "")
							.font(.achemine(.subheadline, bold: true))
							.lineLimit(1)
						if let count = model.filterCount {
							Text(counted(count, "véhicule affiché", "véhicules affichés"))
								.font(.achemine(.caption))
								.foregroundStyle(.secondary)
								.lineLimit(1)
						}
					}
					Spacer(minLength: 0)
				}
				.contentShape(.rect)
			}
			.buttonStyle(.plain)
			NotesButton(networkIds: networkIds) {
				Image(systemName: "info.circle")
					.font(.achemine(.title3))
					.foregroundStyle(Color.accentColor)
					.frame(width: 36, height: 40)
					.contentShape(.rect)
			}
			Button("Retirer le filtre", systemImage: "xmark.circle.fill") { model.setFilter(nil) }
				.labelStyle(.iconOnly)
				.font(.achemine(.title3))
				.foregroundStyle(.secondary)
		}
		.padding(.horizontal, 14)
		.loadingNotes(of: networkIds)
		.presentingInfoSheets()
	}
}

/// L'accessoire de la barre d'onglets s'étirerait sur toute la largeur.
struct DockedFilter: View {
	private static let height: CGFloat = 50
	private static let margin: CGFloat = 14
	static let reservedHeight = height + margin

	var body: some View {
		FilterAccessory()
			.frame(maxWidth: 420, minHeight: Self.height)
			.glassEffect(.regular, in: .capsule)
			.padding(.bottom, Self.margin)
	}
}

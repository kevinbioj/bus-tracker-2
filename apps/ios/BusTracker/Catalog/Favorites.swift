import SwiftUI

struct FavoriteMark: View {
	var body: some View { Image(systemName: "star.fill").font(.caption).foregroundStyle(.yellow).accessibilityLabel("Favori") }
}

struct FavoriteButton: View {
	let isFavorite: Bool
	let toggle: () -> Void

	var body: some View {
		Button(isFavorite ? "Retirer des favoris" : "Mettre en favori", systemImage: isFavorite ? "star.slash" : "star", action: toggle)
	}
}

extension View {
	func favoriteSwipe(_ isFavorite: Bool, toggle: @escaping () -> Void) -> some View {
		swipeActions(edge: .leading) {
			Button("Favori", systemImage: isFavorite ? "star.slash" : "star", action: toggle).tint(.yellow)
		}
	}

	func favoriteActions(_ isFavorite: Bool, toggle: @escaping () -> Void) -> some View {
		favoriteSwipe(isFavorite, toggle: toggle).contextMenu { FavoriteButton(isFavorite: isFavorite, toggle: toggle) }
	}
}

extension AppModel {
	func isFavorite(_ network: Network) -> Bool { settings.favoriteNetworks.contains(network.id) }
	func toggleFavorite(_ network: Network) { settings.favoriteNetworks.formSymmetricDifference([network.id]) }
	func isFavorite(_ line: Line) -> Bool { settings.favoriteLines.contains(line.id) }
	func toggleFavorite(_ line: Line) { settings.favoriteLines.formSymmetricDifference([line.id]) }
	func isFavorite(stop ref: String) -> Bool { settings.favoriteStops.contains(ref) }
	func toggleFavorite(stop ref: String) { settings.favoriteStops.formSymmetricDifference([ref]) }
}

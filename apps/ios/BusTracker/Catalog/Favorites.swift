import SwiftUI

enum Favorite {
	case network(Int), line(Int)
	case stop(String)
}

extension AppModel {
	func isFavorite(_ favorite: Favorite) -> Bool {
		switch favorite {
		case .network(let id): settings.favoriteNetworks.contains(id)
		case .line(let id): settings.favoriteLines.contains(id)
		case .stop(let ref): settings.favoriteStops.contains(ref)
		}
	}

	func toggle(_ favorite: Favorite) {
		switch favorite {
		case .network(let id): settings.favoriteNetworks.formSymmetricDifference([id])
		case .line(let id): settings.favoriteLines.formSymmetricDifference([id])
		case .stop(let ref): settings.favoriteStops.formSymmetricDifference([ref])
		}
	}
}

/// Absente de ce qui n'est pas en favori.
struct FavoriteMark: View {
	let favorite: Favorite
	@Environment(AppModel.self) private var model

	var body: some View {
		if model.isFavorite(favorite) {
			Image(systemName: "star.fill").font(.caption).foregroundStyle(.yellow).accessibilityLabel("Favori")
		}
	}
}

struct FavoriteButton: View {
	let favorite: Favorite
	/// Symbole de ce qui est déjà en favori : l'action proposée ou, dans une barre d'outils, l'état.
	var markedSymbol = "star.slash"
	@Environment(AppModel.self) private var model

	var body: some View {
		let isFavorite = model.isFavorite(favorite)
		Button(isFavorite ? "Retirer des favoris" : "Mettre en favori", systemImage: isFavorite ? markedSymbol : "star") {
			model.toggle(favorite)
		}
	}
}

extension View {
	func favoriteSwipe(_ favorite: Favorite) -> some View { modifier(FavoriteSwipe(favorite: favorite)) }

	func favoriteActions(_ favorite: Favorite) -> some View {
		favoriteSwipe(favorite).contextMenu { FavoriteButton(favorite: favorite) }
	}
}

private struct FavoriteSwipe: ViewModifier {
	let favorite: Favorite
	@Environment(AppModel.self) private var model

	func body(content: Content) -> some View {
		let isFavorite = model.isFavorite(favorite)
		content.swipeActions(edge: .leading) {
			Button("Favori", systemImage: isFavorite ? "star.slash" : "star") { model.toggle(favorite) }.tint(.yellow)
		}
	}
}

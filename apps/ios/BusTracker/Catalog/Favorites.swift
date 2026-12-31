import SwiftUI

enum Favorite: Hashable {
	case network(Int), line(Int)
	case stop(String)
	case platform(String, station: String)
}

extension AppModel {
	func isFavorite(_ favorite: Favorite) -> Bool {
		switch favorite {
		case .network(let id): settings.favoriteNetworks.contains(id)
		case .line(let id): settings.favoriteLines.contains(id)
		case .stop(let ref): settings.favoriteStops.contains(ref)
		case .platform(let ref, _): settings.favoritePlatforms[ref] != nil
		}
	}

	func favorites(among networks: [Network]) -> [Network] { networks.filter { isFavorite(.network($0.id)) } }

	func toggle(_ favorite: Favorite) {
		switch favorite {
		case .network(let id): settings.favoriteNetworks.formSymmetricDifference([id])
		case .line(let id): settings.favoriteLines.formSymmetricDifference([id])
		case .stop(let ref):
			settings.favoriteStops.formSymmetricDifference([ref])
			settings.favoritePlatforms = settings.favoritePlatforms.filter { $0.value != ref }
		case .platform(let ref, let station):
			if isFavorite(favorite) {
				settings.favoritePlatforms[ref] = nil
			} else {
				settings.favoritePlatforms[ref] = station
				settings.favoriteStops.remove(station)
			}
		}
	}
}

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

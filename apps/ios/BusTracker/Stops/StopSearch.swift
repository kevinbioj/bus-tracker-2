import CoreLocation
import SwiftUI

extension AppModel {
	/// En deçà, la carte montre trop de pays pour dire quels arrêts intéressent l'utilisateur.
	private static let surroundingsMinimumZoom = 8.0

	/// Lieu autour duquel chercher d'abord : l'utilisateur ou, si sa position est inconnue, ce que montre la carte.
	var searchOrigin: CLLocationCoordinate2D? {
		location.coordinate ?? (map.zoom >= Self.surroundingsMinimumZoom ? map.region.center : nil)
	}

	/// Les arrêts des environs d'abord. Vide si rien ne correspond, ou si le serveur ne répond pas.
	func searchStops(_ query: String) async -> [StopResult] {
		guard let name = StopName(query) else { return [] }
		return await API.fetch(.stops(named: name, countries: settings.countries, near: searchOrigin))?.items ?? []
	}

	/// Rien si le serveur ne répond pas. Une station qui n'existe plus manque à l'appel.
	func loadFavoriteStops() async -> [StopResult]? {
		if settings.favoriteStops.isEmpty { return [] }
		return await API.fetch(.stops(settings.favoriteStops))?.items.sorted { $0.name.isOrdered(before: $1.name) }
	}
}

struct StopResultRow: View {
	let stop: StopResult
	@Environment(AppModel.self) private var model

	var body: some View {
		Button { model.showOnMap(.stop(stop.ref)) } label: {
			VStack(alignment: .leading, spacing: 6) {
				HStack(spacing: 12) {
					Text(stop.name).font(.achemine(.body, bold: true)).frame(maxWidth: .infinity, alignment: .leading)
					FavoriteMark(favorite: .stop(stop.ref))
				}
				ForEach(stop.networks) { NetworkLines(network: model.catalog.network($0.id), lines: $0.lines) }
			}
			.frame(maxWidth: .infinity, alignment: .leading)
			.contentShape(.rect)
			.accessibilityElement(children: .combine)
		}
		.tint(.primary)
		.favoriteActions(.stop(stop.ref))
	}
}

private struct NetworkLines: View {
	private static let height: CGFloat = 22

	let network: Network?
	let lines: [Line]

	var body: some View {
		HStack(alignment: .top, spacing: 8) {
			NetworkLogo(network: network).frame(width: 44, height: Self.height)
			if !lines.isEmpty {
				FlowLayout(spacing: 4) {
					ForEach(lines) { LineBadge(line: $0, height: Self.height, maxWidth: 72) }
				}
				.padding(.leading, 9)
				.overlay(alignment: .leading) { Rectangle().fill(Color(.separator)).frame(width: 1) }
			}
		}
	}
}

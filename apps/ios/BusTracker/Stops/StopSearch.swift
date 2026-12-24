import CoreLocation
import SwiftUI

/// Station trouvée par son nom. Un quai n'y figure que faute de station à laquelle le rattacher.
nonisolated struct StopResult: Decodable, Identifiable, Sendable {
	struct ServingNetwork: Decodable, Identifiable, Sendable {
		let id: Int
		let lines: [Line]
	}

	let ref: String
	let name: String
	/// Le réseau principal d'abord.
	let networks: [ServingNetwork]

	var id: String { ref }
}

nonisolated struct StopResults: Decodable, Sendable {
	let items: [StopResult]
}

nonisolated extension Endpoint {
	static func stops(_ refs: some Sequence<String>) -> Endpoint<StopResults> {
		.init("stops", query: refs.map { URLQueryItem("ref", $0) })
	}

	static func stops(named query: String, countries: Set<String>, near: CLLocationCoordinate2D?) -> Endpoint<StopResults> {
		var parameters = [URLQueryItem("query", query), .init("countryCodes", countries.sorted().joined(separator: ","))]
		if let near { parameters += [.init("latitude", near.latitude), .init("longitude", near.longitude)] }
		return .init("stops", "search", query: parameters)
	}
}

extension AppModel {
	/// En deçà, la carte montre trop de pays pour dire quels arrêts intéressent l'utilisateur.
	private static let surroundingsMinimumZoom = 8.0
	private static let minimumStopQueryLength = 2
	/// Limite de l'API.
	private static let maximumFavoriteStops = 100

	/// Les arrêts des environs de la carte d'abord. Vide si rien ne correspond, ou si le serveur ne répond pas.
	func searchStops(_ query: String) async -> [StopResult] {
		let query = query.trimmingCharacters(in: .whitespaces)
		guard query.count >= Self.minimumStopQueryLength else { return [] }
		let near = map.zoom >= Self.surroundingsMinimumZoom ? map.region.center : nil
		return await API.fetch(.stops(named: query, countries: settings.countries, near: near))?.items ?? []
	}

	/// Rien si le serveur ne répond pas. Une station qui n'existe plus manque à l'appel.
	func loadFavoriteStops() async -> [StopResult]? {
		if settings.favoriteStops.isEmpty { return [] }
		let refs = settings.favoriteStops.sorted().prefix(Self.maximumFavoriteStops)
		return await API.fetch(.stops(refs))?.items.sorted { $0.name.isOrdered(before: $1.name) }
	}
}

struct StopResultRow: View {
	let stop: StopResult
	@Environment(AppModel.self) private var model

	var body: some View {
		let isFavorite = model.isFavorite(stop: stop.ref)
		Button { model.showOnMap(.stop(stop.ref)) } label: {
			VStack(alignment: .leading, spacing: 6) {
				HStack(spacing: 12) {
					Text(stop.name).font(.achemine(.body, bold: true)).frame(maxWidth: .infinity, alignment: .leading)
					if isFavorite { FavoriteMark() }
				}
				ForEach(stop.networks) { NetworkLines(network: model.catalog.network($0.id), lines: $0.lines) }
			}
			.frame(maxWidth: .infinity, alignment: .leading)
			.contentShape(.rect)
			.accessibilityElement(children: .combine)
		}
		.tint(.primary)
		.favoriteActions(isFavorite) { model.toggleFavorite(stop: stop.ref) }
	}
}

/// Logo du réseau, filet, puis toutes ses lignes, sur autant de rangs qu'il en faut.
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

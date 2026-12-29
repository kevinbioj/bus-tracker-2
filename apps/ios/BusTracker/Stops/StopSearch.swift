import CoreLocation
import SwiftUI

extension AppModel {
	private static let surroundingsMinimumZoom = 8.0

	var searchOrigin: CLLocationCoordinate2D? {
		location.coordinate ?? (map.zoom >= Self.surroundingsMinimumZoom ? map.region.center : nil)
	}

	func searchStops(_ query: String) async -> [StopResult] {
		guard let name = StopName(query) else { return [] }
		return await API.fetch(.stops(named: name, countries: settings.countries, near: searchOrigin))?.items ?? []
	}

	func loadFavoriteStops() async -> [FavoriteStop]? {
		let platforms = settings.favoritePlatforms
		if settings.favoriteStations.isEmpty { return [] }
		async let describedStations = API.fetch(.stops(settings.favoriteStations))
		async let describedPlatforms = platforms.isEmpty ? nil : API.fetch(.stops(platforms.keys))
		guard let stations = await describedStations?.items else { return nil }
		let found = await describedPlatforms?.items ?? []
		let favorites = stations.filter { settings.favoriteStops.contains($0.ref) }.map { FavoriteStop(favorite: .stop($0.ref), stop: $0) }
			+ platforms.compactMap { ref, station in
				let stop = found.first { $0.ref == ref } ?? stations.first { $0.ref == station }
				return stop.map { FavoriteStop(favorite: .platform(ref, station: station), stop: $0) }
			}
		return favorites.sorted { $0.precedes($1) }
	}
}

struct FavoriteStop {
	let favorite: Favorite
	let stop: StopResult

	private var station: String { if case .platform(_, let station) = favorite { station } else { stop.ref } }

	fileprivate func precedes(_ other: FavoriteStop) -> Bool {
		if stop.name != other.stop.name { return stop.name.isOrdered(before: other.stop.name) }
		if station != other.station { return station < other.station }
		guard let first = stop.services.first, let otherFirst = other.stop.services.first else { return stop.ref < other.stop.ref }
		if first.line.id != otherFirst.line.id { return first.line.precedes(otherFirst.line) }
		if first.directionRank != otherFirst.directionRank { return first.directionRank < otherFirst.directionRank }
		return stop.ref < other.stop.ref
	}
}

struct StopResultRow: View {
	let stop: StopResult
	let favorite: Favorite
	@Environment(AppModel.self) private var model

	init(_ stop: StopResult, favorite: Favorite? = nil) {
		self.stop = stop
		self.favorite = favorite ?? .stop(stop.ref)
	}

	var body: some View {
		Button { model.showOnMap(.stop(stop.ref)) } label: {
			VStack(alignment: .leading, spacing: 6) {
				HStack(spacing: 12) {
					HStack(spacing: 6) {
						Text(stop.name).font(.achemine(.body, bold: true))
						if let platform = stop.platformCode { PlatformBadge(code: platform) }
					}
					.frame(maxWidth: .infinity, alignment: .leading)
					FavoriteMark(favorite: favorite)
				}
				if stop.hasDestinations {
					PlatformLines(platform: stop, limit: 2)
				} else {
					ForEach(stop.networks) { NetworkLines(network: model.catalog.network($0.id), lines: $0.lines) }
				}
			}
			.frame(maxWidth: .infinity, alignment: .leading)
			.contentShape(.rect)
			.accessibilityElement(children: .combine)
		}
		.tint(.primary)
		.favoriteActions(favorite)
	}
}

private struct NetworkLines: View {
	let network: Network?
	let lines: [Line]

	var body: some View {
		if lines.isEmpty {
			NetworkLogo(network: network).stopLogoFrame()
		} else {
			FlowLayout(spacing: 4) {
				ForEach(lines) { LineBadge(line: $0, height: LineBadge.stopHeight, maxWidth: 72) }
			}
			.beside(NetworkLogo(network: network))
		}
	}
}

extension LineBadge {
	static let stopHeight: CGFloat = 22
}

extension NetworkLogo {
	fileprivate func stopLogoFrame() -> some View { frame(width: 44, height: LineBadge.stopHeight) }
}

extension View {
	func beside(_ logo: NetworkLogo) -> some View {
		HStack(alignment: .top, spacing: 8) {
			logo.stopLogoFrame()
			padding(.leading, 9).overlay(alignment: .leading) { Rectangle().fill(Color(.separator)).frame(width: 1) }
		}
	}
}

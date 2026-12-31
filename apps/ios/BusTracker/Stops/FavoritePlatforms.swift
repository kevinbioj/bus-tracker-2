import SwiftUI

extension AppModel {
	func loadPlatforms(of station: StopBoard.Stop) async -> [StopResult]? {
		if station.mode == .rail || station.stopPoints.count < 2 { return [] }
		guard let platforms = await API.fetch(.platforms(of: station.ref))?.items else { return nil }
		return platforms.count > 1 && platforms.contains(where: \.hasDestinations) ? platforms : []
	}

	fileprivate func isAnyFavorite(_ platforms: [StopResult], of station: String) -> Bool {
		isFavorite(.stop(station)) || platforms.contains { isFavorite(.platform($0.ref, station: station)) }
	}
}

struct StopFavoriteButton: View {
	let board: StopBoard
	let platforms: [StopResult]
	@Environment(AppModel.self) private var model
	@Environment(\.infoSheet) private var infoSheet

	var body: some View {
		let station = board.stop.ref
		if let platform = platforms.first(where: { $0.ref == board.stopPoint?.ref }) {
			toggle(.platform(platform.ref, station: station))
		} else if platforms.isEmpty || board.stopPoint != nil {
			toggle(.stop(station))
		} else {
			let isMarked = model.isAnyFavorite(platforms, of: station)
			Button(isMarked ? "Modifier les favoris" : "Mettre en favori", systemImage: isMarked ? "star.fill" : "star") {
				infoSheet.wrappedValue = .init { FavoritePlatformsView(station: board.stop, platforms: platforms) }
			}
		}
	}

	private func toggle(_ favorite: Favorite) -> some View {
		FavoriteButton(favorite: favorite, markedSymbol: "star.fill")
			.sensoryFeedback(.selection, trigger: model.isFavorite(favorite))
	}
}

private struct FavoritePlatformsView: View {
	let station: StopBoard.Stop
	let platforms: [StopResult]
	@Environment(AppModel.self) private var model

	private var servesSeveralNetworks: Bool { Set(platforms.flatMap { $0.networks.map(\.id) }).count > 1 }

	var body: some View {
		HalfSheet(title: "Mettre en favori") {
			List {
				Section(title: "\(station.name)") {
					row(.stop(station.ref)) { Text("Toute la station").font(.achemine(.body, bold: true)) }
					ForEach(platforms) { platform in
						row(.platform(platform.ref, station: station.ref)) {
							VStack(alignment: .leading, spacing: 6) {
								if let code = platform.platformCode { PlatformBadge(code: code) }
								if platform.temporary {
									Text("Arrêt provisoire").font(.achemine(.caption, bold: true)).foregroundStyle(Color.extraCall)
								}
								PlatformLines(platform: platform, showsLogos: servesSeveralNetworks)
							}
						}
					}
				}
			}
		}
	}

	private func row(_ favorite: Favorite, @ViewBuilder label: () -> some View) -> some View {
		let isFavorite = model.isFavorite(favorite)
		return Button { model.toggle(favorite) } label: {
			HStack(spacing: 12) {
				label().frame(maxWidth: .infinity, alignment: .leading)
				Image(systemName: isFavorite ? "star.fill" : "star")
					.foregroundStyle(isFavorite ? AnyShapeStyle(.yellow) : AnyShapeStyle(.tertiary))
					.accessibilityHidden(true)
			}
			.contentShape(.rect)
			.accessibilityElement(children: .combine)
		}
		.buttonStyle(.plain)
		.accessibilityAddTraits(isFavorite ? .isSelected : [])
		.sensoryFeedback(.selection, trigger: isFavorite)
	}
}

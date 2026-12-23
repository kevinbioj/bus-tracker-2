import MapKit
import SwiftUI

struct SearchView: View {
	@Environment(AppModel.self) private var model
	@State private var query = ""
	@State private var places = PlaceSearch()

	private var searchedNetworks: [Int] {
		Array(model.settings.favoriteNetworks.union([model.filter?.networkId].compactMap { $0 })).sorted()
	}

	var body: some View {
		let networks = model.displayedNetworks
		List {
			if query.isEmpty {
				let suggested = networks.filter(model.isFavorite)
				if !suggested.isEmpty { Section(title: "Réseaux favoris") { ForEach(suggested) { NetworkRow(network: $0) } } }
			} else {
				let matching = networks.filter { $0.matches(query) }
				if !matching.isEmpty { Section(title: "Réseaux") { ForEach(matching.prefix(8)) { NetworkRow(network: $0) } } }
				let lines = searchedNetworks.flatMap { id in
					(model.catalog.network(id)?.lines ?? []).filter { $0.isActive && $0.number.matches(query) }
				}
				if !lines.isEmpty { Section(title: "Lignes") { ForEach(lines.prefix(12)) { LineRow(line: $0) } } }
				if !places.results.isEmpty {
					Section(title: "Lieux") {
						ForEach(places.results, id: \.self) { result in
							Button { Task { await show(result) } } label: {
								Label {
									VStack(alignment: .leading) {
										Text(result.title)
										if !result.subtitle.isEmpty { Text(result.subtitle).font(.achemine(.caption)).foregroundStyle(.secondary) }
									}
								} icon: { Image(systemName: "mappin.circle.fill") }
							}
							.tint(.primary)
						}
					}
				}
			}
		}
		.overlay {
			if query.isEmpty, model.settings.favoriteNetworks.isEmpty {
				ContentUnavailableView(
					"Rechercher", systemImage: "magnifyingglass",
					description: Text("Un réseau, une ville, une adresse, ou une ligne de vos réseaux favoris."))
			}
		}
		.searchable(text: $query, prompt: "Réseau, ligne ou lieu")
		.navigationTitle("Recherche")
		.onChange(of: query) { places.search(query, near: model.map.region) }
		.task { model.catalog.ensureNetworks(searchedNetworks) }
	}

	private func show(_ completion: MKLocalSearchCompletion) async {
		guard let item = try? await MKLocalSearch(request: .init(completion: completion)).start().mapItems.first else { return }
		model.showPlace(item.location.coordinate)
	}
}

@Observable
private final class PlaceSearch: NSObject, MKLocalSearchCompleterDelegate {
	private(set) var results: [MKLocalSearchCompletion] = []
	@ObservationIgnored private let completer = MKLocalSearchCompleter()

	override init() {
		super.init()
		completer.delegate = self
		completer.resultTypes = [.address, .pointOfInterest]
	}

	func search(_ query: String, near region: MKCoordinateRegion) {
		guard query.count >= 3 else {
			results = []
			return
		}
		completer.region = region
		completer.queryFragment = query
	}

	nonisolated func completerDidUpdateResults(_ completer: MKLocalSearchCompleter) {
		MainActor.assumeIsolated { results = Array(completer.results.prefix(6)) }
	}

	nonisolated func completer(_: MKLocalSearchCompleter, didFailWithError _: any Error) {}
}

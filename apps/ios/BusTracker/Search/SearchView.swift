import MapKit
import SwiftUI

struct SearchView: View {
	/// Un mot courant (« bus ») désigne trop de réseaux pour en charger toutes les lignes.
	private static let maximumNamedNetworks = 15

	@Environment(AppModel.self) private var model
	@State private var query = ""
	@State private var places = PlaceSearch()
	@State private var stops: [StopResult] = []
	@State private var favoriteStops: [StopResult] = []

	private var searchedNetworks: [Int] {
		Array(model.settings.favoriteNetworks.union([model.filter?.networkId].compactMap { $0 })).sorted()
	}

	/// Les environs de l'utilisateur ou, à défaut, ce que montre la carte.
	private var searchedRegion: MKCoordinateRegion {
		model.location.coordinate.map { .init(center: $0, latitudinalMeters: 60_000, longitudinalMeters: 60_000) } ?? model.map.region
	}

	/// Réseaux que la recherche nomme et ce qu'elle leur demande, le mieux désigné d'abord.
	private var namedNetworks: [(id: Int, request: String)] {
		let named = model.displayedNetworks.compactMap { network in
			network.request(in: query).map { (id: network.id, request: $0) }
		}
		return Array(named.sorted { $0.request.count < $1.request.count }.prefix(Self.maximumNamedNetworks))
	}

	/// Celles des réseaux nommés, puis des réseaux favoris ; avant tout, celles dont c'est le numéro exact.
	private var matchingLines: [Line] {
		let requests = namedNetworks + searchedNetworks.map { (id: $0, request: query) }
		let matches = requests.flatMap { id, request in
			let words = request.searchWords
			return (model.catalog.network(id)?.lines ?? [])
				.filter { $0.isActive && $0.matches(request) }
				.map { (line: $0, isExact: $0.number.searchWords == words) }
		}
		return (matches.filter(\.isExact) + matches.filter { !$0.isExact }).map(\.line).uniqued(by: \.id)
	}

	var body: some View {
		let networks = model.displayedNetworks
		let suggested = networks.filter { model.isFavorite(.network($0.id)) }
		List {
			if query.isEmpty {
				let stops = favoriteStops.filter { model.isFavorite(.stop($0.ref)) }
				if !stops.isEmpty { Section(title: "Arrêts favoris") { ForEach(stops) { StopResultRow(stop: $0) } } }
				if !suggested.isEmpty { Section(title: "Réseaux favoris") { ForEach(suggested, content: row) } }
			} else {
				let matching = networks.filter { $0.matches(query) }
				if !matching.isEmpty { Section(title: "Réseaux") { ForEach(matching.prefix(8), content: row) } }
				let lines = matchingLines
				if !lines.isEmpty { Section(title: "Lignes") { ForEach(lines.prefix(12), content: row) } }
				if !stops.isEmpty { Section(title: "Arrêts") { ForEach(stops) { StopResultRow(stop: $0) } } }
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
			if query.isEmpty, suggested.isEmpty, model.settings.favoriteStops.isEmpty {
				ContentUnavailableView(
					"Rechercher", systemImage: "magnifyingglass",
					description: Text("Un réseau, un arrêt, une ville, une adresse, ou une ligne de vos réseaux favoris. Pour un autre réseau, précisez son nom : « LiA 15 »."))
			}
		}
		.searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Réseau, ligne, arrêt ou lieu")
		.navigationTitle("Recherche")
		.onChange(of: query) { places.search(query, near: searchedRegion) }
		.task(id: query) {
			// Une requête par mot saisi suffit, pas une par lettre.
			guard (try? await Task.sleep(for: .milliseconds(250))) != nil else { return }
			model.catalog.ensureNetworks(namedNetworks.map(\.id))
			let found = await model.searchStops(query)
			if !Task.isCancelled { stops = found }
		}
		.task(id: model.settings.favoriteStops) {
			// Hors ligne, les favoris resteraient masqués.
			if let loaded = await retry(every: 5, model.loadFavoriteStops) { favoriteStops = loaded }
		}
		.task { model.catalog.ensureNetworks(searchedNetworks) }
	}

	private func row(_ network: Network) -> some View {
		Button { model.showAlone(networkId: network.id) } label: { NetworkLabel(network: network).contentShape(.rect) }
			.tint(.primary)
			.favoriteActions(.network(network.id))
	}

	private func row(_ line: Line) -> some View {
		Button { model.showAlone(line) } label: { LineCard(line: line, showsNetwork: true) }
			.buttonStyle(.plain)
			.cardRow()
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
}

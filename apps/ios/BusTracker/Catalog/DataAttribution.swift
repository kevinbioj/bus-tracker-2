import SwiftUI

nonisolated struct DataSource: Decodable, Sendable {
	struct License: Decodable, Sendable { let name: String }

	let license: License?
}

nonisolated extension Endpoint {
	static func dataSources(ofNetwork id: Int) -> Endpoint<[DataSource]> { .init("networks", "\(id)", "data-sources") }
}

nonisolated extension [DataSource] {
	/// Une course ne dit pas de quelle source elle vient : toutes les licences du réseau sont citées, et rien n'est supposé de
	/// celles qui manquent. Rien si aucune n'est connue.
	fileprivate var licenses: String? {
		let names = Set(compactMap { $0.license?.name }).sorted()
		guard !names.isEmpty else { return nil }
		return names.joined(separator: ", ") + (contains { $0.license == nil } ? " et autres sources" : "")
	}
}

/// Réseaux dont les données sont publiées sous les mêmes licences.
struct Attribution: Identifiable {
	fileprivate(set) var networks: [String]
	fileprivate let licenses: String?

	var id: String { text }

	var text: String {
		let networks = networks.joined(separator: ", ")
		return licenses.map { "Données \(networks) · \($0)" } ?? "Sources des données \(networks)"
	}

	/// La page ne sait chercher qu'un réseau à la fois.
	var page: URL {
		let page = Site.page("attributions")
		return networks.count == 1 ? page.appending(queryItems: [.init("q", networks[0])]) : page
	}
}

extension Catalog {
	/// Celles déjà chargées. Un réseau sans source connue n'y figure pas : la page des attributions ne le connaît pas non plus.
	func attributions(of networkIds: [Int]) -> [Attribution] {
		networkIds.reduce(into: []) { attributions, id in
			guard let name = network(id)?.name, let sources = dataSources[id], !sources.isEmpty else { return }
			let licenses = sources.licenses
			if let index = attributions.firstIndex(where: { $0.licenses == licenses }) {
				attributions[index].networks.append(name)
			} else {
				attributions.append(.init(networks: [name], licenses: licenses))
			}
		}
	}
}

/// Mention des licences, au bout d'une liste. L'écran qui la montre charge les sources avec `loadingDataSources`.
struct DataAttribution: View {
	let networkIds: [Int]
	@Environment(AppModel.self) private var model

	var body: some View {
		ForEach(model.catalog.attributions(of: networkIds)) { attribution in
			Link(destination: attribution.page) {
				Text(attribution.text)
					.font(.achemine(.caption))
					.underline()
					.foregroundStyle(.secondary)
					.multilineTextAlignment(.center)
					.frame(maxWidth: .infinity)
					// Détachée de la liste, et au plus près du bas, où s'ajoute déjà la marge de l'écran.
					.padding(.top, 24)
					.padding(.bottom, 4)
					.contentShape(.rect)
			}
			.buttonStyle(.plain)
			.accessibilityHint("Ouvre les attributions des sources sur le site")
		}
		.cardRow()
	}
}

extension View {
	func loadingDataSources(of networkIds: [Int]) -> some View { modifier(DataSourcesLoading(networkIds: networkIds)) }
}

private struct DataSourcesLoading: ViewModifier {
	let networkIds: [Int]
	@Environment(AppModel.self) private var model

	func body(content: Content) -> some View {
		content.task(id: networkIds) {
			for id in networkIds { await model.catalog.loadDataSources(ofNetwork: id) }
		}
	}
}

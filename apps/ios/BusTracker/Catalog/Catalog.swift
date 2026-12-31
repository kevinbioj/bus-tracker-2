import SwiftUI

@Observable
final class Catalog {
	private static let retryInterval = 5.0

	private(set) var networks: [Network] = []
	private(set) var regions: [Region] = []
	private(set) var failed = false
	private(set) var lines: [Int: Line] = [:]
	private(set) var notes: [Int: [NetworkNote]] = [:]
	private(set) var dataSources: [Int: [DataSource]] = [:]

	private var detailedNetworks: [Int: Network] = [:]
	@ObservationIgnored private var loadedAt: [Int: Date] = [:]
	@ObservationIgnored private var ensuredNetworks: Set<Int> = []
	@ObservationIgnored private let networkLoads = SharedLoads<Int, Void>()
	@ObservationIgnored private let lineLoads = SharedLoads<Int, Void>()

	func ensureLoaded() async {
		await retry(every: Self.retryInterval) {
			await load()
			return networks.isEmpty || regions.isEmpty ? nil : ()
		}
	}

	func load() async {
		async let loadedNetworks = API.fetch(.networks)
		async let loadedRegions = API.fetch(.regions)
		if let loaded = await loadedNetworks { networks = loaded.sorted { $0.name.isOrdered(before: $1.name) } }
		if let loaded = await loadedRegions { regions = loaded.sorted { $0.sortOrder < $1.sortOrder } }
		failed = networks.isEmpty
	}

	func network(_ id: Int?) -> Network? {
		guard let id else { return nil }
		return detailedNetworks[id] ?? networks.first { $0.id == id }
	}

	func region(_ id: Int?) -> Region? { regions.first { $0.id == id } }

	func byRegion(_ networks: [Network]) -> (regions: [(region: Region, networks: [Network])], others: [Network]) {
		let groups = Dictionary(grouping: networks) { region($0.regionId)?.id }
		return (regions.compactMap { region in groups[region.id].map { (region, $0) } }, groups[nil] ?? [])
	}

	func line(_ id: Int?) -> Line? { id.flatMap { lines[$0] } }

	func timeZone(ofNetwork id: Int?) -> TimeZone { network(id)?.timeZone ?? .current }

	/// `force` : les véhicules en ligne par ligne, livrés avec le réseau, doivent être ceux de l'instant.
	func loadNetwork(_ id: Int, force: Bool = false) async {
		if !force, let date = loadedAt[id], date.timeIntervalSinceNow > -300 { return }
		await networkLoads.value(for: id) { await self.fetchNetwork(id) }
	}

	func refreshNetwork(_ id: Int) async {
		await retry(every: Self.retryInterval) {
			await loadNetwork(id, force: true)
			return network(id)?.lines
		}
	}

	private func fetchNetwork(_ id: Int) async {
		guard var network = await API.fetch(.network(id)) else { return }
		let lines = (network.lines ?? []).map { line in
			var line = line
			line.networkId = id
			return line
		}
		network.lines = lines
		loadedAt[id] = .now
		detailedNetworks[id] = network
		self.lines.merge(lines.map { ($0.id, $0) }) { $1 }
	}

	func loadNotes(ofNetwork id: Int) async {
		if let loaded = await API.fetch(.notes(ofNetwork: id)) { notes[id] = loaded }
	}

	func loadDataSources(ofNetwork id: Int) async {
		guard dataSources[id] == nil else { return }
		if let loaded = await API.fetch(.dataSources(ofNetwork: id)) { dataSources[id] = loaded }
	}

	func ensureNetworks(_ ids: some Sequence<Int>) {
		for id in Set(ids) where loadedAt[id] == nil && ensuredNetworks.insert(id).inserted {
			Task {
				await retry(every: Self.retryInterval) {
					await loadNetwork(id)
					return loadedAt[id]
				}
			}
		}
	}

	func ensureLines(_ ids: some Sequence<Int>) {
		for id in Set(ids) where lines[id] == nil {
			Task { await loadLine(id) }
		}
	}

	@discardableResult
	func loadLine(_ id: Int) async -> Line? {
		if let line = lines[id] { return line }
		await lineLoads.value(for: id) {
			if let line = await API.fetch(.line(id)) { self.register([line]) }
		}
		return lines[id]
	}

	func register(_ lines: [Line]) {
		let missing = lines.filter { self.lines[$0.id] == nil }
		if !missing.isEmpty { self.lines.merge(missing.map { ($0.id, $0) }) { known, _ in known } }
	}
}

struct CatalogLoading: ViewModifier {
	let networkIds: [Int]
	let load: (Catalog, Int) async -> Void
	@Environment(AppModel.self) private var model

	func body(content: Content) -> some View {
		content.task(id: networkIds) {
			for id in networkIds { await load(model.catalog, id) }
		}
	}
}

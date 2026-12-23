import Foundation

/// Référentiel : réseaux, régions et lignes, gardés en mémoire et partagés par tous les écrans.
@Observable
final class Catalog {
	private(set) var networks: [Network] = []
	private(set) var regions: [Region] = []
	private(set) var failed = false
	private(set) var lines: [Int: Line] = [:]

	private var detailedNetworks: [Int: Network] = [:]
	@ObservationIgnored private var loadedAt: [Int: Date] = [:]
	@ObservationIgnored private var pendingNetworks: Set<Int> = []
	@ObservationIgnored private var ensuredNetworks: Set<Int> = []
	@ObservationIgnored private var pendingLines: Set<Int> = []

	func load() async {
		do {
			async let networks = API.get(.networks)
			async let regions = API.get(.regions)
			self.networks = try await networks.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
			self.regions = try await regions.sorted { $0.sortOrder < $1.sortOrder }
			failed = false
		} catch {
			failed = networks.isEmpty
		}
	}

	func network(_ id: Int?) -> Network? {
		guard let id else { return nil }
		return detailedNetworks[id] ?? networks.first { $0.id == id }
	}

	func line(_ id: Int?) -> Line? { id.flatMap { lines[$0] } }

	func timeZone(ofNetwork id: Int?) -> TimeZone { network(id)?.timeZone ?? .current }

	/// Lignes comprises. Sans `force`, une réponse de moins de cinq minutes est réutilisée.
	func loadNetwork(_ id: Int, force: Bool = false) async {
		if !force, let date = loadedAt[id], date.timeIntervalSinceNow > -300 { return }
		guard pendingNetworks.insert(id).inserted else { return }
		defer { pendingNetworks.remove(id) }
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

	/// Réessaie jusqu'à y parvenir : sans leurs lignes, les départs de ces réseaux resteraient masqués.
	func ensureNetworks(_ ids: some Sequence<Int>) {
		for id in Set(ids) where ensuredNetworks.insert(id).inserted {
			Task {
				while loadedAt[id] == nil {
					await loadNetwork(id)
					if loadedAt[id] == nil { try? await Task.sleep(for: .seconds(5)) }
				}
			}
		}
	}

	func ensureLines(_ ids: some Sequence<Int>) {
		for id in Set(ids) where lines[id] == nil && pendingLines.insert(id).inserted {
			Task {
				defer { pendingLines.remove(id) }
				if let line = await API.fetch(.line(id)) { register([line]) }
			}
		}
	}

	/// Texte d'un contributeur, où les lignes sont citées par leur identifiant.
	func plainText(_ html: String) -> String { html.plainText { line($0)?.number } }

	/// La version livrée avec son réseau, plus complète, l'emporte.
	func register(_ lines: [Line]) {
		let missing = lines.filter { self.lines[$0.id] == nil }
		if !missing.isEmpty { self.lines.merge(missing.map { ($0.id, $0) }) { known, _ in known } }
	}
}

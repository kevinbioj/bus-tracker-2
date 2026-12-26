import UIKit

nonisolated struct StopDepartures: Decodable, Sendable {
	struct Stop: Decodable, Sendable { let name: String }

	let stop: Stop
	let departures: [Departure]
	let at: Timestamp
}

extension StopDepartures {
	/// Portée et limite des départs que sert l'API : au-delà, rien ne dit s'il y en a d'autres.
	private static let horizon = 2 * 3600.0
	private static let limit = 15

	/// Instant à partir duquel ces départs ne disent plus rien des suivants.
	var end: Date {
		let horizon = at.date.addingTimeInterval(Self.horizon)
		return departures.count < Self.limit ? horizon : min(horizon, departures.last?.time.date ?? horizon)
	}
}

nonisolated extension Endpoint {
	static func departures(from ref: String, lines: [Int] = []) -> Endpoint<StopDepartures> {
		.init("stops", ref, "departures", query: lines.map { .init("lineId", $0) })
	}
}

struct PicturedLine {
	let line: Line
	var picture: UIImage?
}

struct Passage: Identifiable {
	let id: Int
	let departure: Departure
	let line: PicturedLine

	var destination: String { departure.destination ?? departure.stopName }
}

/// Départs d'une station, dans l'ordre de passage.
struct Board {
	struct Destination: Identifiable {
		let name: String
		/// Les deux prochains.
		let passages: [Passage]

		var id: String { name }
	}

	/// Ce que demande un tableau : les départs d'une station ou d'un quai, de toutes ses lignes si aucune n'est précisée.
	private struct Request: Hashable {
		let ref: String
		var lines: [Int] = []
	}

	let stopName: String
	/// Seulement si le tableau est celui d'une ligne.
	var line: PicturedLine?
	let passages: [Passage]
	let loadedAt: Date
	/// Instant à partir duquel ce tableau ne dit plus rien des prochains départs.
	let end: Date

	func upcoming(at date: Date) -> [Passage] { passages.filter { $0.departure.time.date >= date } }

	/// Direction par direction, par ordre alphabétique dans chacune.
	func destinations(at date: Date) -> [Destination] {
		DirectionGroups.split(passages) { $0.departure }.flatMap { direction in
			// Sur tous les passages, même partis : un terminus ne doit pas changer de nom d'une minute à l'autre.
			let names = Terminus.names(of: direction.map(\.destination))
			let upcoming = Dictionary(grouping: direction.filter { $0.departure.time.date >= date }) {
				names[$0.destination] ?? $0.destination
			}
			return upcoming.sorted { $0.key.isOrdered(before: $1.key) }.map { name, passages in
				Destination(name: name, passages: Array(passages.prefix(2)))
			}
		}
	}

	static func lines(servedAt stop: String) async -> [Line] {
		await API.fetchOrRecall(.stops([stop]))?.items.first?.networks.flatMap(\.lines) ?? []
	}

	static func load(_ stop: String, line id: Int, among served: [Line]) async -> Board? {
		guard var board = await load([.init(ref: stop, lines: [id])], among: served) else { return nil }
		if let line = served.first(where: { $0.id == id }) {
			board.line = .init(line: line, picture: await LinePictures.load([line], fitting: pictureBounds)[id])
		} else {
			board.line = board.passages.first?.line
		}
		return board
	}

	/// Tous les départs de la station, si aucune direction n'est choisie.
	static func load(_ stop: String, directions: [LineDirection], among served: [Line]) async -> Board? {
		let known = Set(served.map(\.id))
		// Changer d'arrêt ne vide pas ce choix : celui d'une autre station ne compte plus.
		let selected = directions.filter { $0.stop == stop && (served.isEmpty || known.contains($0.line)) }
		let wholeLines = Set(selected.filter(\.platforms.isEmpty).map(\.line))
		var linesByPlatform: [String: Set<Int>] = [:]
		for direction in selected where !wholeLines.contains(direction.line) {
			for platform in direction.platforms { linesByPlatform[platform, default: []].insert(direction.line) }
		}
		// Quai par quai : l'API limite chaque réponse, que l'autre direction remplirait pour moitié.
		var requests = linesByPlatform.map { Request(ref: $0, lines: $1.sorted()) }
		if !wholeLines.isEmpty { requests.append(.init(ref: stop, lines: wholeLines.sorted())) }
		return await load(requests.isEmpty ? [.init(ref: stop)] : requests, among: served) { departure in
			selected.isEmpty || selected.contains { $0.includes(departure) }
		}
	}

	private static func load(
		_ requests: [Request], among served: [Line], where isWanted: (Departure) -> Bool = { _ in true }
	) async -> Board? {
		// Sans réseau, les départs relevés plus tôt valent mieux que rien, tant qu'il en reste à venir.
		let found = await withTaskGroup(of: StopDepartures?.self) { group in
			for request in requests {
				group.addTask { await API.fetchOrRecall(.departures(from: request.ref, lines: request.lines)) }
			}
			return await group.reduce(into: [StopDepartures]()) { found, board in if let board { found.append(board) } }
		}
		// Une réponse manquante ferait passer une direction choisie pour sans départ.
		guard let first = found.first, found.count == requests.count else { return nil }
		let end = found.map(\.end).min() ?? first.at.date
		let departures = found.flatMap(\.departures).filter { $0.time.date <= end && isWanted($0) }.sorted { $0.time.date < $1.time.date }

		var lines = Dictionary(served.map { ($0.id, $0) }) { first, _ in first }
		let shown = Set(departures.compactMap(\.lineId))
		lines.merge(await Line.load(shown.subtracting(lines.keys))) { known, _ in known }
		let pictures = await LinePictures.load(shown.compactMap { lines[$0] }, fitting: pictureBounds)
		let passages = departures.enumerated().compactMap { index, departure in
			departure.lineId.flatMap { lines[$0] }.map { line in
				Passage(id: index, departure: departure, line: .init(line: line, picture: pictures[line.id]))
			}
		}
		// Sans aucune ligne, le tableau passerait à tort pour vide.
		if passages.isEmpty, !departures.isEmpty { return nil }
		return .init(
			stopName: first.stop.name, passages: passages, loadedAt: found.map(\.at.date).min() ?? first.at.date, end: end)
	}

	/// À la taille où elles s'affichent au plus : chaque minute de la chronologie en emporte une copie.
	private static let pictureBounds = CGSize(width: 64, height: 22)
}

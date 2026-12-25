import UIKit

nonisolated struct StopDepartures: Decodable, Sendable {
	struct Stop: Decodable, Sendable {
		struct Point: Decodable, Sendable {
			let ref: String
			let name: String?
			let platformCode: String?
		}

		let name: String
		@Defaulted var stopPoints: [Point]
	}

	let stop: Stop
	/// Le quai demandé, si c'en était un.
	let stopPointRef: String?
	let departures: [Departure]
	let at: Timestamp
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

/// Départs d'une station ou d'un quai, dans l'ordre de passage.
struct Board {
	struct Destination: Identifiable {
		let name: String
		/// Les deux prochains.
		let passages: [Passage]

		var id: String { name }
	}

	/// Portée et limite du tableau que sert l'API : au-delà, rien ne dit s'il y a d'autres départs.
	private static let horizon = 2 * 3600.0
	private static let limit = 15

	let stopName: String
	/// Seulement si le tableau est celui d'un quai.
	var platformCode: String?
	/// Seulement si le tableau est celui d'une ligne.
	var line: PicturedLine?
	let passages: [Passage]
	let loadedAt: Date

	/// Instant à partir duquel ce tableau ne dit plus rien des prochains départs.
	var end: Date {
		let horizon = loadedAt.addingTimeInterval(Self.horizon)
		return passages.count < Self.limit ? horizon : min(horizon, passages.last?.departure.time.date ?? horizon)
	}

	func upcoming(at date: Date) -> [Passage] { passages.filter { $0.departure.time.date >= date } }

	/// Celles d'une même direction se suivent. La direction du prochain départ d'abord, et sa destination en tête.
	func destinations(at date: Date) -> [Destination] {
		let upcoming: [[Passage]] = directions.map { $0.filter { $0.departure.time.date >= date } }.filter { !$0.isEmpty }
		return upcoming.sorted { $0[0].id < $1[0].id }.flatMap { direction in
			var names: [String] = []
			for passage in direction where !names.contains(passage.destination) { names.append(passage.destination) }
			return names.map { name in
				Destination(name: name, passages: Array(direction.filter { $0.destination == name }.prefix(2)))
			}
		}
	}

	/// L'API ne dit pas le sens d'un départ, mais les branches d'une même direction partent du même quai.
	private var directions: [[Passage]] {
		passages.reduce(into: []) { groups, passage in
			let isSame = { (other: Passage) in
				other.departure.stopRef == passage.departure.stopRef || other.destination == passage.destination
			}
			let joined = groups.filter { $0.contains(where: isSame) }.flatMap(\.self) + [passage]
			groups.removeAll { $0.contains(where: isSame) }
			groups.append(joined.sorted { $0.id < $1.id })
		}
	}

	static func lines(servedAt stop: String) async -> [Line] {
		await API.fetchOrRecall(.stops([stop]))?.items.first?.networks.flatMap(\.lines) ?? []
	}

	static func load(_ stop: String, line id: Int, among served: [Line]) async -> Board? {
		guard var board = await load(stop, lines: [id], among: served) else { return nil }
		if let line = served.first(where: { $0.id == id }) {
			board.line = .init(line: line, picture: await LinePictures.load([line], fitting: pictureBounds)[id])
		} else {
			board.line = board.passages.first?.line
		}
		return board
	}

	static func load(_ stop: String, platform: String? = nil, lines selected: [Int], among served: [Line]) async -> Board? {
		// Sans réseau, les départs relevés plus tôt valent mieux que rien, tant qu'il en reste à venir.
		guard let found = await API.fetchOrRecall(.departures(from: platform ?? stop, lines: filter(selected, among: served)))
		else { return nil }

		var lines = Dictionary(served.map { ($0.id, $0) }) { first, _ in first }
		let shown = Set(found.departures.compactMap(\.lineId))
		lines.merge(await Line.load(shown.subtracting(lines.keys))) { known, _ in known }
		let pictures = await LinePictures.load(shown.compactMap { lines[$0] }, fitting: pictureBounds)
		let passages = found.departures.enumerated().compactMap { index, departure in
			departure.lineId.flatMap { lines[$0] }.map { line in
				Passage(id: index, departure: departure, line: .init(line: line, picture: pictures[line.id]))
			}
		}
		// Sans aucune ligne, le tableau passerait à tort pour vide.
		if passages.isEmpty, !found.departures.isEmpty { return nil }
		let point = found.stop.stopPoints.first { $0.ref == found.stopPointRef }
		return .init(
			stopName: point?.name ?? found.stop.name, platformCode: point?.platformCode, passages: passages, loadedAt: found.at.date)
	}

	/// À la taille où elles s'affichent au plus : chaque minute de la chronologie en emporte une copie.
	private static let pictureBounds = CGSize(width: 64, height: 22)

	/// Changer d'arrêt ne vide pas le choix des lignes : celles de l'ancien ne doivent pas vider le tableau du nouveau.
	private static func filter(_ selected: [Int], among served: [Line]) -> [Int] {
		if served.isEmpty { return selected }
		let known = Set(served.map(\.id))
		return selected.filter(known.contains)
	}
}

import Foundation

/// Départs d'une même ligne répartis par direction : le sens 0 du GTFS puis le 1, à défaut par ordre alphabétique.
nonisolated enum DirectionGroups {
	static func split<Item>(_ items: [Item], by departure: (Item) -> Departure) -> [[Item]] {
		let departures = items.map(departure)
		// Quand le sens manque, ou vaut 0 partout faute d'être renseigné dans le GTFS, reste le quai : les branches d'une même
		// direction partent du même.
		var groups = departures.indices.reduce(into: [[Int]]()) { groups, index in
			let isSame = { (group: [Int]) in group.contains { areAlike(departures[$0], departures[index]) } }
			let joined = groups.filter(isSame).flatMap(\.self) + [index]
			groups.removeAll(where: isSame)
			groups.append(joined)
		}
		let sense = { (group: [Int]) in group.lazy.compactMap { departures[$0].direction }.first }
		if Set(groups.compactMap(sense)).count > 1 {
			for direction in [JourneyDirection.outbound, .inbound] {
				let joined = groups.filter { sense($0) == direction }.flatMap(\.self)
				groups.removeAll { sense($0) == direction }
				if !joined.isEmpty { groups.append(joined) }
			}
		}
		return groups
			.map { group in
				(group: group.sorted(), rank: sense(group)?.rank ?? 2, name: names(of: group.map { departures[$0] }).first ?? "")
			}
			.sorted { $0.rank == $1.rank ? $0.name.isOrdered(before: $1.name) : $0.rank < $1.rank }
			.map { $0.group.map { items[$0] } }
	}

	private static func areAlike(_ a: Departure, _ b: Departure) -> Bool {
		if let one = a.direction, let other = b.direction, one != other { return false }
		return a.stopRef == b.stopRef || (a.destination != nil && a.destination == b.destination)
	}

	private static func names(of departures: [Departure]) -> [String] {
		departures.compactMap(\.destination).sorted { $0.isOrdered(before: $1) }
	}
}

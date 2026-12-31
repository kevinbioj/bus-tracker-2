import Foundation

/// Certains réseaux ajoutent à la destination la lettre du quai d'arrivée : « Boulingrin A », « Boulingrin B ».
nonisolated enum Terminus {
	/// Nom commun à chaque destination, d'une même ligne dans une même direction. Une lettre sans pendant reste : « La
	/// Gardette Tram A » n'est pas un quai. Les chiffres aussi : « Campus 2 » n'est pas « Campus ».
	static func names(of destinations: some Sequence<String>) -> [String: String] {
		let variants = Dictionary(grouping: Set(destinations)) { $0.replacing(/\ [A-Z]$/, with: "") }
		return variants.reduce(into: [:]) { names, variant in
			for destination in variant.value { names[destination] = variant.value.count > 1 ? variant.key : destination }
		}
	}

	static func label(of destinations: [String]) -> String {
		let names = names(of: destinations)
		return destinations.compactMap { names[$0] }.uniqued(by: \.self).joined(separator: " / ")
	}
}

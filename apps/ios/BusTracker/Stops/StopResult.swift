import CoreLocation

/// Station trouvée par son nom. Un quai n'y figure que faute de station à laquelle le rattacher.
nonisolated struct StopResult: Decodable, Identifiable, Sendable {
	struct ServingNetwork: Decodable, Identifiable, Sendable {
		let id: Int
		let lines: [Line]
	}

	let ref: String
	let name: String
	let latitude: Double
	let longitude: Double
	/// Dans l'ordre d'affichage.
	let networks: [ServingNetwork]

	var id: String { ref }
	/// Tous réseaux mêlés, pour une liste qui ne les sépare pas.
	var lines: [Line] { networks.flatMap(\.lines).inNetworkOrder() }
}

nonisolated struct StopResults: Decodable, Sendable {
	let items: [StopResult]
}

/// Saisie assez longue pour que l'API y cherche un nom d'arrêt.
nonisolated struct StopName: Sendable {
	fileprivate let text: String

	init?(_ query: String) {
		text = query.trimmingCharacters(in: .whitespaces)
		if text.count < 2 { return nil }
	}
}

nonisolated extension Endpoint {
	/// L'API n'accepte que cent stations à la fois.
	static func stops(_ refs: some Sequence<String>) -> Endpoint<StopResults> {
		.init("stops", query: refs.sorted().prefix(100).map { URLQueryItem("ref", $0) })
	}

	static func stops(named name: StopName, countries: Set<String>, near: CLLocationCoordinate2D?) -> Endpoint<StopResults> {
		var parameters = [URLQueryItem("query", name.text), .init("countryCodes", countries.sorted().joined(separator: ","))]
		if let near { parameters += [.init("latitude", near.latitude), .init("longitude", near.longitude)] }
		return .init("stops", "search", query: parameters)
	}
}

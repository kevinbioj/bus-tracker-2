nonisolated struct Changes<Item: Decodable & Sendable>: Decodable, Sendable {
	/// Numéro de l'abonnement en vigueur : la première réponse à une nouvelle demande est celle où il change.
	let seq: Int
	let upsert: [Item]
	let remove: [String]
	/// Posé par `RealtimeClient` quand ces différences partent de zéro, et non de ce qui avait été reçu.
	var replacesEverything = false

	private enum CodingKeys: CodingKey { case seq, upsert, remove }
}

/// Copie locale d'une collection que le serveur tient à jour en n'envoyant que les différences.
nonisolated struct Mirror<Item: Decodable & Identifiable & Sendable>: Sendable where Item.ID == String {
	private(set) var items: [String: Item] = [:]

	mutating func apply(_ changes: Changes<Item>) {
		if changes.replacesEverything { items = [:] }
		for id in changes.remove { items[id] = nil }
		for item in changes.upsert { items[item.id] = item }
	}
}

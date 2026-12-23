nonisolated struct Changes<Item: Decodable & Sendable>: Decodable, Sendable {
	/// Numéro de l'abonnement en vigueur : la première réponse à une nouvelle demande est celle où il change.
	let seq: Int
	let upsert: [Item]
	let remove: [String]
}

/// Copie locale d'une collection que le serveur tient à jour en n'envoyant que les différences.
nonisolated struct Mirror<Item: Decodable & Identifiable & Sendable>: Sendable where Item.ID == String {
	private(set) var items: [String: Item] = [:]
	private var expectsEverything = false

	/// Le serveur a oublié ce qu'il avait envoyé. L'ancien contenu reste affiché en attendant le nouveau.
	mutating func expectEverything() { expectsEverything = true }

	mutating func apply(_ changes: Changes<Item>) {
		if expectsEverything { items = [:] }
		expectsEverything = false
		for id in changes.remove { items[id] = nil }
		for item in changes.upsert { items[item.id] = item }
	}
}

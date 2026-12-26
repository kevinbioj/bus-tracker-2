/// Ce que l'app affiche, départs ou desserte, suit la même cadence. En secondes.
enum Freshness {
	static let refreshInterval = 15.0
	/// Âge au-delà duquel ce qui n'a pas pu être rafraîchi ne vaut plus d'être montré.
	static let maximumAge = 120.0
}

import Foundation

/// Lien d'un widget vers l'app, qui le lit avec ceux du site (`SiteLink`).
nonisolated enum AppLink {
	static let stopParameter = "stop"

	/// Sans arrêt, ouvre simplement l'app.
	static func stop(_ ref: String?) -> URL? {
		var components = URLComponents()
		components.scheme = "bustracker"
		components.host = ""
		if let ref { components.queryItems = [.init(name: stopParameter, value: ref)] }
		return components.url
	}
}

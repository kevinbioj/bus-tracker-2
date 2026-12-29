import Foundation

nonisolated enum AppLink {
	static let stopParameter = "stop"

	static func stop(_ ref: String?) -> URL? {
		var components = URLComponents()
		components.scheme = "bustracker"
		components.host = ""
		if let ref { components.queryItems = [.init(name: stopParameter, value: ref)] }
		return components.url
	}
}

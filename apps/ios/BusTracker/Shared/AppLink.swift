import Foundation

nonisolated enum AppLink {
	static let stopParameter = "stop"
	static let journeyParameter = "marker-id"

	static func stop(_ ref: String?) -> URL? { url(stopParameter, ref) }
	static func journey(_ id: String) -> URL? { url(journeyParameter, id) }

	private static func url(_ parameter: String, _ value: String?) -> URL? {
		var components = URLComponents()
		components.scheme = "bustracker"
		components.host = ""
		if let value { components.queryItems = [.init(name: parameter, value: value)] }
		return components.url
	}
}

import Foundation

nonisolated extension API {
	/// `URLCache` n'écrit sur le disque que lorsqu'il le juge bon : une extension est souvent arrêtée avant.
	@concurrent
	@discardableResult
	static func fetchOrRecall<Response>(_ endpoint: Endpoint<Response>) async -> Response? {
		guard let (response, data) = await load(endpoint) else { return recall(endpoint) }
		try? data.write(to: file(for: endpoint), options: .atomic)
		return response
	}

	@concurrent
	static func recallOrFetch<Response>(_ endpoint: Endpoint<Response>) async -> Response? {
		guard let known = recall(endpoint) else { return await fetchOrRecall(endpoint) }
		Task { await fetchOrRecall(endpoint) }
		return known
	}

	private static func recall<Response>(_ endpoint: Endpoint<Response>) -> Response? {
		(try? Data(contentsOf: file(for: endpoint))).flatMap { try? JSONDecoder().decode(Response.self, from: $0) }
	}

	private static func file<Response>(for endpoint: Endpoint<Response>) -> URL {
		AppGroup.caches.appending(path: "api-\(endpoint.url.absoluteString.digest)")
	}
}

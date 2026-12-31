import Foundation

nonisolated enum Site {
	private static let host = "bus-tracker.fr"

	static let api = URL(string: "https://\(host)/api")!
	static let realtime = URL(string: "wss://\(host)/api/ws")!

	static let discord = URL(string: "https://discord.gg/DpwtEU4qBg")!

	static func page(_ path: String) -> URL { URL(string: "https://\(host)/\(path)")! }
}

nonisolated struct Endpoint<Response: Decodable & Sendable>: Sendable {
	let url: URL

	init(_ path: String..., query: [URLQueryItem] = []) {
		var url = path.reduce(Site.api) { $0.appending(component: $1) }
		if !query.isEmpty { url.append(queryItems: query) }
		self.url = url
	}
}

nonisolated struct Command: Sendable {
	let request: URLRequest

	init(_ method: String, _ path: String..., body: [String: String]? = nil) {
		var request = URLRequest(url: path.reduce(Site.api) { $0.appending(component: $1) })
		request.httpMethod = method
		if let body {
			request.httpBody = try? JSONEncoder().encode(body)
			request.setValue("application/json", forHTTPHeaderField: "Content-Type")
		}
		self.request = request
	}
}

nonisolated extension URLQueryItem {
	init(_ name: String, _ value: some CustomStringConvertible) { self.init(name: name, value: value.description) }
}

nonisolated enum API {
	private static let session: URLSession = {
		let configuration = URLSessionConfiguration.default
		configuration.timeoutIntervalForRequest = 15
		return URLSession(configuration: configuration)
	}()

	@concurrent
	private static func get<Response>(_ endpoint: Endpoint<Response>, keepingIn file: URL?) async throws -> Response {
		let (data, response) = try await session.data(from: endpoint.url)
		guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
		let decoded = try JSONDecoder().decode(Response.self, from: data)
		if let file { try? data.write(to: file, options: .atomic) }
		return decoded
	}

	@concurrent
	@discardableResult
	static func send(_ command: Command) async -> Int? {
		let response = try? await session.data(for: command.request).1
		return (response as? HTTPURLResponse)?.statusCode
	}

	static func fetch<Response>(_ endpoint: Endpoint<Response>) async -> Response? { await fetch(endpoint, keepingIn: nil) }

	private static func fetch<Response>(_ endpoint: Endpoint<Response>, keepingIn file: URL?) async -> Response? {
		do {
			return try await get(endpoint, keepingIn: file)
		} catch {
			if error is DecodingError { print("✘ Réponse illisible :", endpoint.url, error) }
			return nil
		}
	}

	/// `URLCache` n'écrit sur le disque que lorsqu'il le juge bon : une extension est souvent arrêtée avant.
	@discardableResult
	static func fetchOrRecall<Response>(_ endpoint: Endpoint<Response>) async -> Response? {
		await fetch(endpoint, keepingIn: file(for: endpoint)) ?? recall(endpoint)
	}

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

func poll(every seconds: @autoclosure () -> Double, _ body: () async -> Void) async {
	while !Task.isCancelled {
		await body()
		try? await Task.sleep(for: .seconds(seconds()))
	}
}

@discardableResult
func retry<Value>(every seconds: Double, _ attempt: () async -> Value?) async -> Value? {
	while !Task.isCancelled {
		if let value = await attempt() { return value }
		try? await Task.sleep(for: .seconds(seconds))
	}
	return nil
}

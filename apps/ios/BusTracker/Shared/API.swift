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

nonisolated struct ItemList<Item: Decodable & Sendable>: Decodable, Sendable {
	let items: [Item]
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
	@discardableResult
	static func send(_ command: Command) async -> Int? {
		let response = try? await session.data(for: command.request).1
		return (response as? HTTPURLResponse)?.statusCode
	}

	static func fetch<Response>(_ endpoint: Endpoint<Response>) async -> Response? { await load(endpoint)?.response }

	@concurrent
	static func load<Response>(_ endpoint: Endpoint<Response>) async -> (response: Response, data: Data)? {
		do {
			let (data, response) = try await session.data(from: endpoint.url)
			guard (response as? HTTPURLResponse)?.statusCode == 200 else { return nil }
			return (try JSONDecoder().decode(Response.self, from: data), data)
		} catch {
			if error is DecodingError { print("✘ Réponse illisible :", endpoint.url, error) }
			return nil
		}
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

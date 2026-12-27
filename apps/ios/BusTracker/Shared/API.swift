import Foundation

nonisolated enum Site {
	private static let host = "bus-tracker.fr"

	static let api = URL(string: "https://\(host)/api")!
	static let realtime = URL(string: "wss://\(host)/api/ws")!

	static let discord = URL(string: "https://discord.gg/DpwtEU4qBg")!

	static func page(_ path: String) -> URL { URL(string: "https://\(host)/\(path)")! }
}

/// Une adresse de l'API et ce qu'elle renvoie. Chaque domaine déclare les siennes à côté de ses modèles.
nonisolated struct Endpoint<Response: Decodable & Sendable>: Sendable {
	let url: URL

	init(_ path: String..., query: [URLQueryItem] = []) {
		var url = path.reduce(Site.api) { $0.appending(component: $1) }
		if !query.isEmpty { url.append(queryItems: query) }
		self.url = url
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
	private static func get<Response>(_ endpoint: Endpoint<Response>, keepingIn file: URL? = nil) async throws -> Response {
		let (data, response) = try await session.data(from: endpoint.url)
		guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
		let decoded = try JSONDecoder().decode(Response.self, from: data)
		if let file { try? data.write(to: file, options: .atomic) }
		return decoded
	}

	/// Rien en cas d'échec : l'écran garde ce qu'il avait. Seule une réponse illisible, signe d'un contrat qui
	/// a changé, mérite une trace.
	static func fetch<Response>(_ endpoint: Endpoint<Response>, keepingIn file: URL? = nil) async -> Response? {
		do {
			return try await get(endpoint, keepingIn: file)
		} catch {
			if error is DecodingError { print("✘ Réponse illisible :", endpoint.url, error) }
			return nil
		}
	}

	/// En cas d'échec, la dernière réponse reçue ainsi, si ancienne soit-elle. `URLCache` n'écrit sur le disque que lorsqu'il
	/// le juge bon : une extension est souvent arrêtée avant.
	static func fetchOrRecall<Response>(_ endpoint: Endpoint<Response>) async -> Response? {
		let file = URL.cachesDirectory.appending(path: "api-\(endpoint.url.absoluteString.digest)")
		if let response = await fetch(endpoint, keepingIn: file) { return response }
		return (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode(Response.self, from: $0) }
	}
}

func poll(every seconds: Double, _ body: () async -> Void) async {
	while !Task.isCancelled {
		await body()
		try? await Task.sleep(for: .seconds(seconds))
	}
}

/// Rien si la tâche est annulée avant d'aboutir.
@discardableResult
func retry<Value>(every seconds: Double, _ attempt: () async -> Value?) async -> Value? {
	while !Task.isCancelled {
		if let value = await attempt() { return value }
		try? await Task.sleep(for: .seconds(seconds))
	}
	return nil
}

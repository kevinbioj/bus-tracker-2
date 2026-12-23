import Foundation

/// Adresses du site, que l'app partage et sait ouvrir : `?marker-id=`, `?line-id=`, `?network-id=`,
/// `#lng,lat,zoom`, `data/networks/1`, `data/lines/8`, `data/vehicles/10056`. S'y ajoutent `?stop=` et
/// `?nearby=1`, propres à l'app.
enum SiteLink {
	case data(Route?)
	case map(viewport: Viewport?, route: Route?, filter: Filter?)

	enum Filter {
		case network(Int)
		/// Le réseau de ces lignes reste à trouver.
		case lines([Int])
	}

	init?(_ url: URL) {
		guard let components = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return nil }
		let segments = [components.host ?? ""] + components.path.split(separator: "/").map(String.init)
		if let data = segments.prefix(2).firstIndex(of: "data") {
			self = .data(Self.page(Array(segments[(data + 1)...])))
			return
		}

		let query = Dictionary(
			(components.queryItems ?? []).map { ($0.name, $0.value ?? "") }, uniquingKeysWith: { first, _ in first })
		let position = components.fragment?.split(separator: ",").compactMap { Double($0) }
		let route: Route? =
			if query["nearby"] != nil { .nearby }
			else if let ref = query["stop"] { .stop(ref) }
			else { query["marker-id"].map(Route.journey) }
		let lineIds = (query["line-id"] ?? "").split(separator: ",").compactMap { Int($0) }
		let filter: Filter? = lineIds.isEmpty ? query["network-id"].flatMap(Int.init).map(Filter.network) : .lines(lineIds)
		self = .map(viewport: position.flatMap(Viewport.init(longitudeLatitudeZoom:)), route: route, filter: filter)
	}

	static func network(_ id: Int) -> URL { Site.page("data/networks/\(id)") }
	static func line(_ id: Int) -> URL { Site.page("data/lines/\(id)") }
	static func vehicle(_ id: Int) -> URL { Site.page("data/vehicles/\(id)") }
	static func journey(_ id: String) -> URL {
		Site.page("?marker-id=\(id.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? id)")
	}

	private static func page(_ segments: [String]) -> Route? {
		guard segments.count == 2, let id = Int(segments[1]) else { return nil }
		return switch segments[0] {
		case "networks": .network(id)
		case "lines": .line(id)
		case "vehicles": .vehicle(id)
		default: nil
		}
	}
}

import Foundation

/// Adresses du site, que l'app sait ouvrir ; `?stop=` et `?nearby=1` lui sont propres. Liste dans le README.
enum SiteLink {
	case data(DataRoute?)
	case map(viewport: Viewport?, route: SheetRoute?, filter: Filter?)

	enum Filter {
		case network(Int)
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
		let route: SheetRoute? =
			if query["nearby"] != nil { .nearby }
			else if let ref = query[AppLink.stopParameter] { .stop(ref) }
			else { query[AppLink.journeyParameter].map(SheetRoute.journey) }
		let lineIds = (query["line-id"] ?? "").split(separator: ",").compactMap { Int($0) }
		let filter: Filter? = lineIds.isEmpty ? query["network-id"].flatMap(Int.init).map(Filter.network) : .lines(lineIds)
		self = .map(viewport: position.flatMap(Viewport.init(longitudeLatitudeZoom:)), route: route, filter: filter)
	}

	private static func page(_ segments: [String]) -> DataRoute? {
		guard segments.count == 2, let id = Int(segments[1]) else { return nil }
		return switch segments[0] {
		case "networks": .network(id)
		case "lines": .line(id)
		case "vehicles": .vehicle(id)
		default: nil
		}
	}
}

import SwiftUI

struct JourneyGirouette: View {
	struct Content {
		let route: SheetRoute
		let girouette: Girouette
	}

	let content: Content

	var body: some View {
		ZStack { GirouetteView(girouette: content.girouette).id(content.route).transition(.opacity) }
			.padding(.horizontal, 16)
			.padding(.top, 20)
			// Déborde d'un point sur la barre : un arrondi de pixel laisserait un filet clair entre les deux.
			.background(Color.girouettePane.padding(.bottom, -1).ignoresSafeArea())
	}
}

nonisolated struct LineGirouette: Decodable, Sendable {
	@Lossy var girouette: Girouette?
}

nonisolated extension Departure {
	var girouetteEndpoint: Endpoint<LineGirouette>? {
		lineId.map { id in
			let query = [("direction", direction?.rawValue), ("destination", destination)]
			return .init("lines", "\(id)", "girouette", query: query.compactMap { name, value in value.map { .init(name, $0) } })
		}
	}
}

extension AppModel {
	func hasGirouette(_ route: SheetRoute) -> Bool { girouette(of: route) != nil }

	func girouette(for route: SheetRoute?) -> JourneyGirouette.Content? {
		guard let route, let girouette = girouette(of: route) else { return nil }
		return .init(route: route, girouette: girouette)
	}

	func loadGirouette(of journey: ScheduledJourney, from endpoint: Endpoint<LineGirouette>?) async {
		let found = if let endpoint { await API.fetch(endpoint) } else { LineGirouette?.none }
		guard !Task.isCancelled else { return }
		if let found {
			scheduledGirouettes[journey] = found.girouette.map(Remote.loaded) ?? .unavailable
		} else if scheduledGirouettes[journey] == nil {
			scheduledGirouettes[journey] = .unavailable
		}
	}

	private func girouette(of route: SheetRoute) -> Girouette? {
		switch route {
		case .journey(let id):
			switch live.journeys[id]?.details {
			case .loaded(let journey): return journey.girouette(line: catalog.line(journey.lineId))
			case .loading, nil: return .off
			case .unavailable: return nil
			}
		case .scheduledJourney(let journey):
			switch scheduledGirouettes[journey] {
			case .loaded(let girouette): return girouette
			case .unavailable:
				let departure = departure(of: journey)
				return .automatic(line: catalog.line(departure.lineId), destination: departure.headsign)
			case .loading, nil: return .off
			}
		case .stop, .nearby, .liveLines: return nil
		}
	}
}

nonisolated extension UIColor {
	static let girouettePane = UIColor(hex: "1D1D1B")!
}

extension Color {
	static let girouettePane = Color(uiColor: .girouettePane)
}

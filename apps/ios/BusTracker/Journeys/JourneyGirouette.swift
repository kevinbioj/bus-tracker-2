import SwiftUI

struct JourneyGirouette: View {
	struct Content {
		let route: Route
		let girouette: Girouette
	}

	let content: Content

	var body: some View {
		// D'un véhicule à l'autre, seul l'afficheur change : le fond, lui, reste noir pendant le fondu.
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
	func hasGirouette(_ route: Route) -> Bool {
		switch route {
		case .journey(let id): live.journeys[id]?.details.isUnavailable != true
		case .scheduledJourney: true
		default: false
		}
	}

	func girouette(for route: Route?) -> JourneyGirouette.Content? {
		guard let route, hasGirouette(route) else { return nil }
		return .init(route: route, girouette: girouette(of: route))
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

	private func girouette(of route: Route) -> Girouette {
		switch route {
		case .journey(let id):
			return live.journeys[id]?.details.value.map { $0.girouette(line: catalog.line($0.lineId)) } ?? .off
		case .scheduledJourney(let journey):
			switch scheduledGirouettes[journey] {
			case .loaded(let girouette): return girouette
			case .unavailable:
				let departure = departure(of: journey)
				return .automatic(line: catalog.line(departure.lineId), destination: departure.headsign)
			case .loading, nil: return .off
			}
		default: return .off
		}
	}
}

extension View {
	func girouetteToolbar(_ hasGirouette: Bool) -> some View {
		toolbarBackground(Color.girouettePane, for: .navigationBar)
			.toolbarBackgroundVisibility(hasGirouette ? .visible : .automatic, for: .navigationBar)
			.toolbarColorScheme(hasGirouette ? .dark : nil, for: .navigationBar)
	}
}

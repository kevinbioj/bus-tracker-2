import SwiftUI

@main
struct BusTrackerWatchApp: App {
	@State private var model = NearbyModel()
	@Environment(\.scenePhase) private var scenePhase

	var body: some Scene {
		WindowGroup {
			NavigationStack {
				NearbyList()
					.navigationTitle("À proximité")
					.navigationDestination(for: Passage.self) { CallsView(passage: $0).navigationTitle("Desserte") }
			}
				.environment(model)
				.font(.achemine(.body))
				// Poignet baissé, l'app n'est plus active : ni position ni requêtes, pour ménager la batterie.
				.task(id: scenePhase) { if scenePhase == .active { await model.follow() } }
		}
	}
}

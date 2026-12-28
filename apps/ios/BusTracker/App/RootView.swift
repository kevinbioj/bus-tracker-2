import SwiftUI

struct RootView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		@Bindable var model = model
		TabView(selection: $model.tab) {
			Tab("Carte", systemImage: "map.fill", value: AppTab.map) { MapScreen() }
			Tab("Données", systemImage: "list.bullet.rectangle.portrait.fill", value: AppTab.data) {
				NavigationStack(path: $model.dataPath) {
					NetworksView().navigationDestination(for: Route.self) { RouteView(route: $0) }
				}
			}
			Tab("Réglages", systemImage: "gearshape.fill", value: AppTab.settings) { SettingsView() }
				.badge(model.unreadAnnouncementCount)
			Tab(value: AppTab.search, role: .search) {
				NavigationStack { SearchView() }
			}
		}
		.tabBarMinimizeBehavior(.onScrollDown)
		.tabViewBottomAccessory(isEnabled: model.filter != nil && model.sheet.root == nil) { FilterAccessory() }
		.sheet(item: $model.modal) { modal in
			Group {
				switch modal {
				case .onboarding: OnboardingView()
				case .details: DetailSheetView()
				case .tool(.filter): FilterPicker()
				case .tool(.displayOptions): DisplayOptionsView()
				}
			}
			.environment(model)
		}
	}
}

struct RouteView: View {
	let route: Route

	var body: some View {
		Group {
			switch route {
			case .journey(let id): JourneyView(id: id)
			case .stop(let ref): StopView(ref: ref)
			case .nearby: NearbyView()
			case .liveLines: LiveLinesView()
			case .region(let id): RegionView(id: id)
			case .network(let id): NetworkView(id: id)
			case .line(let id): LineView(id: id)
			case .vehicle(let id): VehicleView(id: id)
			case .journeyActivity(let id): JourneyActivityView(id: id)
			case .scheduledJourney(let journey): ScheduledJourneyView(journey: journey)
			}
		}
		.presentingInfoSheets()
	}
}

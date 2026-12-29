import SwiftUI

struct RootView: View {
	@Environment(AppModel.self) private var model

	private var showsDockedDetails: Bool { model.isDocked && model.tab == .map && model.sheet.root != nil }

	var body: some View {
		@Bindable var model = model
		TabView(selection: $model.tab) {
			Tab("Carte", systemImage: "map.fill", value: AppTab.map) { MapScreen() }
			Tab("Données", systemImage: "list.bullet.rectangle.portrait.fill", value: AppTab.data) {
				NavigationStack(path: $model.dataPath) {
					NetworksView().readableWidth().navigationDestination(for: Route.self) { route in
						RouteView(route: route).id(route)
					}
				}
			}
			Tab("Réglages", systemImage: "gearshape.fill", value: AppTab.settings) { SettingsView() }
				.badge(model.unreadAnnouncementCount)
			Tab(value: AppTab.search, role: .search) {
				NavigationStack { SearchView().readableWidth() }
			}
		}
		.tabBarMinimizeBehavior(.onScrollDown)
		.tabViewBottomAccessory(isEnabled: model.filter != nil && model.sheet.root == nil && !model.isDocked) { FilterAccessory() }
		.overlay(alignment: .leading) {
			if showsDockedDetails { DockedDetails().transition(.move(edge: .leading).combined(with: .opacity)) }
		}
		.animation(.smooth(duration: 0.3), value: showsDockedDetails)
		.onGeometryChange(for: Bool.self) { $0.size.width >= DetailSheet.dockingWidth } action: { model.isDocked = $0 }
		.onGeometryChange(for: CGFloat.self) { $0.size.height + $0.safeAreaInsets.top + $0.safeAreaInsets.bottom } action: {
			model.windowHeight = $0
		}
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
			.draggableSheetOnMac()
		}
	}
}

/// Hors de l'onglet, dont la barre du haut repousserait le titre de la fiche sous ses boutons.
private struct DockedDetails: View {
	private static let tabBarHeight: CGFloat = 56
	@Environment(\.hasVerticalBar) private var hasVerticalBar

	var body: some View {
		DetailSheetView()
			.frame(width: DetailSheet.dockedWidth)
			.background(Color(.systemBackground))
			.clipShape(.rect(cornerRadius: 24))
			.shadow(color: .black.opacity(0.18), radius: 12, y: 4)
			.padding(DetailSheet.dockedMargin)
			.padding(.top, hasVerticalBar ? 0 : Self.tabBarHeight)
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
		.readableWidth()
		.presentingInfoSheets()
	}
}

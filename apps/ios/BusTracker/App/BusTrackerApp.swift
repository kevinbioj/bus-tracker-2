import SwiftUI

@main
struct BusTrackerApp: App {
	@UIApplicationDelegateAdaptor private var launch: Launch
	@State private var model = AppModel()
	@Environment(\.scenePhase) private var scenePhase

	init() {
		UIFont.applyAchemine()
		Analytics.start()
	}

	var body: some Scene {
		WindowGroup {
			RootView()
				.environment(model)
				.font(.achemine(.body))
				.onOpenURL { model.open($0) }
				.task { await model.start(openedByLink: launch.hasLink) }
		}
		.onChange(of: scenePhase, initial: true) { _, phase in
			switch phase {
			case .active:
				model.realtime.start()
				Task { await model.convertWidgetImages() }
			case .background:
				model.realtime.stop()
				model.updateWidgets()
				Task { await model.keepFavoriteStopsForWidgets() }
			default: break
			}
		}
	}
}

/// `onOpenURL` n'est appelé qu'après le lancement : seule la scène dit d'emblée si un lien l'a provoqué.
private final class Launch: NSObject, UIApplicationDelegate {
	private(set) var hasLink = false

	func application(
		_: UIApplication, configurationForConnecting session: UISceneSession, options: UIScene.ConnectionOptions
	) -> UISceneConfiguration {
		hasLink = !options.urlContexts.isEmpty
		let configuration = UISceneConfiguration(name: nil, sessionRole: session.role)
		configuration.delegateClass = WindowDelegate.self
		return configuration
	}
}

private final class WindowDelegate: NSObject, UIWindowSceneDelegate {
	func scene(_ scene: UIScene, willConnectTo _: UISceneSession, options _: UIScene.ConnectionOptions) {
		// Sur Mac, la fenêtre s'arrêterait sinon bien avant la largeur d'un téléphone. Ailleurs, le système décide.
		(scene as? UIWindowScene)?.sizeRestrictions?.minimumSize = .init(width: 375, height: 560)
	}
}

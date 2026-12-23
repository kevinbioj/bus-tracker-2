import MapKit
import SwiftUI

/// Tient la carte hors de SwiftUI : la caméra, les gestes, et les couches qui dessinent ce qu'on leur donne.
@Observable
final class MapController: NSObject {
	enum Target {
		case vehicle(String)
		case stop(StopMark)
	}

	nonisolated struct VisibleArea: Equatable, Sendable {
		let bounds: Bounds
		let zoom: Double
	}

	nonisolated struct Style: Equatable, Sendable {
		let theme: MapTheme
		let background: MapBackground
	}

	/// Des repères seulement : commerces et arrêts d'Apple disputeraient la place à nos propres arrêts.
	private static let landmarks = MKPointOfInterestFilter(including: [
		.airport, .hospital, .university, .stadium, .museum, .park, .nationalPark, .beach, .zoo,
	])
	/// Barre d'onglets, surmontée du filtre actif.
	private static let tabBarHeight: CGFloat = 130
	/// Portée d'un toucher, en points.
	private static let reach = 24.0

	@ObservationIgnored fileprivate let mapView = MKMapView()
	@ObservationIgnored let vehicles: VehicleLayer
	@ObservationIgnored let stops: StopLayer
	@ObservationIgnored let paths: PathLayer
	@ObservationIgnored private let labels: LabelLayout

	/// Emprise de la carte une fois immobile ; rien tant qu'elle ne s'est pas affichée.
	private(set) var visibleArea: VisibleArea?
	private(set) var tracking = MKUserTrackingMode.none

	@ObservationIgnored var onTap: (Target?) -> Void = { _ in }
	@ObservationIgnored var onUserPan: () -> Void = {}
	/// Hauteur que la feuille recouvre, en bas : la carte se centre dans ce qui reste visible.
	@ObservationIgnored var coveredHeight: () -> CGFloat = { 0 }

	var zoom: Double { mapView.zoom }
	var height: CGFloat { mapView.bounds.height }
	var region: MKCoordinateRegion { mapView.region }

	@ObservationIgnored @Stored("current-location") private var lastViewport = Viewport.france
	@ObservationIgnored private var settling: Task<Void, Never>?

	override init() {
		labels = LabelLayout(mapView: mapView)
		vehicles = VehicleLayer(mapView: mapView, labels: labels)
		stops = StopLayer(mapView: mapView, labels: labels)
		paths = PathLayer(mapView: mapView, labels: labels)
		super.init()
		mapView.delegate = self
		mapView.isPitchEnabled = false
		// Le point de l'utilisateur garde son bleu : aux couleurs de l'app, il passerait pour un véhicule.
		mapView.tintColor = .systemBlue
		let tap = UITapGestureRecognizer(target: self, action: #selector(handleTap))
		tap.delegate = self
		mapView.addGestureRecognizer(tap)
		mapView.registerForTraitChanges([UITraitUserInterfaceStyle.self]) { [stops] (_: MKMapView, _) in stops.mapAppearanceChanged() }
	}

	func apply(_ style: Style) {
		mapView.overrideUserInterfaceStyle =
			switch style.theme {
			case .auto: .unspecified
			case .light: .light
			case .dark: .dark
			}
		switch style.background {
		case .standard:
			let configuration = MKStandardMapConfiguration(elevationStyle: .flat, emphasisStyle: .muted)
			configuration.pointOfInterestFilter = Self.landmarks
			mapView.preferredConfiguration = configuration
		case .satellite:
			mapView.preferredConfiguration = MKHybridMapConfiguration(elevationStyle: .flat)
		}
		// Le fond satellite compte comme sombre, quel que soit le thème.
		stops.mapAppearanceChanged()
	}

	// MARK: Caméra

	func restoreViewport() { center(on: lastViewport, animated: false) }

	func center(on viewport: Viewport, animated: Bool = true) {
		let size = mapView.bounds.size
		guard size.width > 0 else { return }
		// Un suivi en cours ramènerait aussitôt la carte sur l'utilisateur.
		if mapView.userTrackingMode != .none { mapView.setUserTrackingMode(.none, animated: false) }
		let units = Viewport.mapPointsPerPoint(atZoom: viewport.zoom)
		let camera = mapView.camera.copy() as! MKMapCamera
		let current = mapView.centerCoordinate

		// `setVisibleMapRect` ajoute les marges de la carte à l'emprise demandée : répété pendant un suivi, il
		// dézoomerait à chaque fois. La caméra, elle, garde exactement son échelle.
		camera.centerCoordinateDistance *= units * MKMetersPerMapPointAtLatitude(viewport.center.latitude)
			/ (mapView.mapPointsPerPoint * MKMetersPerMapPointAtLatitude(current.latitude))

		// Au milieu de ce que la feuille laisse visible, la carte pouvant être tournée.
		let anchor = mapView.point(for: current)
		let (dx, dy) = (anchor.x - size.width / 2, anchor.y - (size.height - coveredHeight()) / 2)
		let heading = camera.heading * .pi / 180
		var center = MKMapPoint(viewport.center)
		center.x += (dx * cos(heading) - dy * sin(heading)) * units
		center.y += (dx * sin(heading) + dy * cos(heading)) * units
		camera.centerCoordinate = center.coordinate
		mapView.setCamera(camera, animated: animated)
	}

	/// Ne déplace la carte que si le point est caché, ou presque.
	func reveal(_ coordinate: CLLocationCoordinate2D) {
		let visible = mapView.bounds.inset(by: .init(top: 110, left: 40, bottom: coveredHeight() + 40, right: 40))
		if !visible.contains(mapView.point(for: coordinate)) {
			center(on: .init(center: coordinate, zoom: zoom))
		}
	}

	func fit(_ coordinates: [CLLocationCoordinate2D]) {
		let rect = coordinates.map(MKMapPoint.init).reduce(MKMapRect.null) {
			$0.union(.init(origin: $1, size: .init(width: 1, height: 1)))
		}
		let minimum = Double(mapView.bounds.width) * Viewport.mapPointsPerPoint(atZoom: 15)
		let padded = rect.insetBy(dx: min(0, (rect.width - minimum) / 2), dy: min(0, (rect.height - minimum) / 2))
		let bottom = max(Self.tabBarHeight, coveredHeight())
		mapView.setVisibleMapRect(padded, edgePadding: .init(top: 90, left: 40, bottom: bottom, right: 40), animated: true)
	}

	var visibleCenter: CLLocationCoordinate2D {
		let size = mapView.bounds.size
		return mapView.convert(.init(x: size.width / 2, y: (size.height - coveredHeight()) / 2), toCoordinateFrom: mapView)
	}

	// MARK: Utilisateur

	/// Seulement une fois l'accès accordé : la carte le demanderait d'elle-même, à contretemps.
	func showUser() { mapView.showsUserLocation = true }

	func trackUser() { mapView.setUserTrackingMode(.follow, animated: true) }

	func cycleTracking() {
		mapView.setUserTrackingMode(mapView.userTrackingMode == .follow ? .followWithHeading : .follow, animated: true)
	}

	// MARK: Toucher

	@objc private func handleTap(_ recognizer: UITapGestureRecognizer) {
		let target = target(at: recognizer.location(in: mapView))
		if target != nil { UISelectionFeedbackGenerator().selectionChanged() }
		onTap(target)
	}

	private func target(at point: CGPoint) -> Target? {
		let vehicle = vehicles.nearest(to: point).flatMap { $0.distance < Self.reach ? $0 : nil }
		let stop = stops.nearest(to: point).flatMap { $0.distance < Self.reach ? $0 : nil }
		// À distance comparable, le véhicule l'emporte : il est dessiné par-dessus.
		if let vehicle, vehicle.distance <= (stop?.distance ?? .infinity) + 6 { return .vehicle(vehicle.id) }
		return stop.map { .stop($0.mark) }
	}
}

extension MapController: UIGestureRecognizerDelegate {
	func gestureRecognizer(_: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith _: UIGestureRecognizer) -> Bool { true }
}

extension MapController: MKMapViewDelegate {
	func mapView(_ mapView: MKMapView, viewFor annotation: any MKAnnotation) -> MKAnnotationView? {
		(annotation as? any DrawnAnnotation)?.makeView(in: mapView)
	}

	func mapView(_: MKMapView, didAdd _: [MKAnnotationView]) { labels.schedule() }

	func mapView(_: MKMapView, rendererFor overlay: any MKOverlay) -> MKOverlayRenderer {
		(overlay as? any DrawnOverlay)?.makeRenderer() ?? MKOverlayRenderer(overlay: overlay)
	}

	/// MapKit ne dit pas si c'est l'utilisateur qui déplace la carte : seuls ses gestes en cours le révèlent.
	func mapView(_ mapView: MKMapView, regionWillChangeAnimated _: Bool) {
		let gestures = mapView.subviews.first?.gestureRecognizers ?? []
		if gestures.contains(where: { [.began, .changed, .ended].contains($0.state) }) { onUserPan() }
	}

	func mapViewDidChangeVisibleRegion(_: MKMapView) {
		vehicles.cameraMoved()
		labels.layoutWhileMoving()
	}

	func mapView(_: MKMapView, regionDidChangeAnimated _: Bool) {
		settling?.cancel()
		settling = Task { [weak self] in
			try? await Task.sleep(for: .milliseconds(200))
			if !Task.isCancelled { self?.cameraSettled() }
		}
	}

	private func cameraSettled() {
		guard mapView.bounds.width > 0 else { return }
		lastViewport = .init(center: mapView.centerCoordinate, zoom: mapView.zoom)
		visibleArea = .init(bounds: mapView.visibleBounds, zoom: mapView.zoom)
		vehicles.cameraSettled()
		labels.layout()
	}

	func mapView(_: MKMapView, didChange mode: MKUserTrackingMode, animated _: Bool) { tracking = mode }
}

struct MapCanvas: UIViewRepresentable {
	let controller: MapController

	func makeUIView(context _: Context) -> MKMapView { controller.mapView }
	func updateUIView(_: MKMapView, context _: Context) {}
}

import MapKit
import SwiftUI

@Observable
final class MapController: NSObject {
	enum Target {
		case vehicle(VehicleMarker)
		case stop(ref: String, CLLocationCoordinate2D)
		/// Arrêt de la course affichée.
		case call(stopRef: String, CLLocationCoordinate2D)
	}

	nonisolated struct VisibleArea: Equatable, Sendable {
		let bounds: Bounds
		let zoom: Double
	}

	/// Des repères seulement : commerces et arrêts d'Apple disputeraient la place à nos propres arrêts.
	private static let landmarks = MKPointOfInterestFilter(including: [
		.airport, .hospital, .university, .stadium, .museum, .park, .nationalPark, .beach, .zoo,
	])
	/// Barre d'onglets, surmontée du filtre actif.
	private static let tabBarHeight: CGFloat = 130
	private static let edgeMargin: CGFloat = 8
	/// Portée d'un toucher, en points.
	private static let reach = 24.0
	/// Avance, en points, de ce qui prime à distance comparable.
	private static let advantage = 6.0
	private static let followedZooms = 10.0...19.0
	/// En mètres. Au-delà, la carte saute à destination : l'animation traverserait le pays.
	private static let longestAnimatedMove = 10_000.0

	@ObservationIgnored fileprivate let canvas = MapCanvasView()
	@ObservationIgnored private let mapView = MKMapView()
	@ObservationIgnored let vehicles: VehicleLayer
	@ObservationIgnored let stops: StopLayer
	@ObservationIgnored private let journeyPath: JourneyPathLayer
	@ObservationIgnored let linePaths: LinePathLayer
	@ObservationIgnored let calls: PathStopLayer
	@ObservationIgnored private let lineStops: PathStopLayer
	@ObservationIgnored private let labels: LabelLayout

	private(set) var visibleArea: VisibleArea?
	private(set) var tracking = MKUserTrackingMode.none
	private(set) var isDark = false
	@ObservationIgnored private(set) var isMovedByUser = false

	@ObservationIgnored var onTap: (Target?) -> Void = { _ in }
	@ObservationIgnored var onUserPan: () -> Void = {}
	@ObservationIgnored var onSettle: () -> Void = {}
	/// Ce que la fiche recouvre d'une carte de la taille donnée : la carte se centre dans ce qui reste visible.
	@ObservationIgnored var coveredInsets: (CGSize) -> UIEdgeInsets = { _ in .zero }
	/// La carte a changé de taille : fenêtre redimensionnée, appareil tourné, plié ou déplié.
	@ObservationIgnored var onResize: () -> Void = {}
	/// Ce que l'app pose au bord de la carte, en plus de la zone sûre.
	@ObservationIgnored var ownMargins = UIEdgeInsets.zero { didSet { updateMargins() } }
	@ObservationIgnored private var largestSafeArea = UIEdgeInsets.zero

	/// En suivi, la carte ne montre que la course, et n'accepte plus que le zoom, autour d'elle.
	@ObservationIgnored var isReservedToJourney = false {
		didSet {
			veil.isHidden = !isReservedToJourney
			mapView.showsUserLocation = canShowUser && !isReservedToJourney
		}
	}
	@ObservationIgnored private var canShowUser = false
	@ObservationIgnored private var followedZoom: Double?
	/// Couvre la carte en suivi, boussole comprise, et n'y reconnaît que le pincement. Le zoom de MapKit se ferait autour
	/// des doigts, ou du milieu de l'écran : le véhicule s'écarterait.
	@ObservationIgnored private let veil = UIView()
	@ObservationIgnored private var pinched: Viewport?
	@ObservationIgnored var onFollowedZoom: (Double) -> Void = { _ in }

	var zoom: Double { mapView.zoom }
	var region: MKCoordinateRegion { mapView.region }
	private var covered: UIEdgeInsets {
		var covered = coveredInsets(mapView.bounds.size)
		// Une barre verticale n'occupe qu'un des deux côtés.
		covered.left += canvas.safeAreaInsets.left
		covered.right += canvas.safeAreaInsets.right
		return covered
	}
	private var visibleMiddle: CGPoint { mapView.bounds.size.middle(within: covered) }

	@ObservationIgnored @Stored("current-location") private var lastViewport = Viewport.france
	@ObservationIgnored private var settling: Task<Void, Never>?
	@ObservationIgnored private var resizing: Task<Void, Never>?

	override init() {
		labels = LabelLayout(mapView: mapView)
		vehicles = VehicleLayer(mapView: mapView, labels: labels)
		stops = StopLayer(mapView: mapView, labels: labels)
		journeyPath = JourneyPathLayer(mapView: mapView)
		calls = PathStopLayer(mapView: mapView, labels: labels, style: .journey)
		lineStops = PathStopLayer(mapView: mapView, labels: labels, style: .lines)
		linePaths = LinePathLayer(mapView: mapView, stopLayer: lineStops)
		super.init()
		mapView.delegate = self
		vehicles.onGlide = { [unowned self] in vehicleGlided($0) }
		vehicles.onDotsChange = { [unowned self] in journeyPath.isAboveDots = $0 }
		mapView.isPitchEnabled = false
		// Le point de l'utilisateur garde son bleu : aux couleurs de l'app, il passerait pour un véhicule.
		mapView.tintColor = .systemBlue
		let tap = UITapGestureRecognizer(target: self, action: #selector(handleTap))
		tap.delegate = self
		mapView.addGestureRecognizer(tap)
		veil.isHidden = true
		veil.addGestureRecognizer(UIPinchGestureRecognizer(target: self, action: #selector(handlePinch)))
		// À côté de la carte et non dedans : MapKit y poserait sa boussole par-dessus.
		for view in [mapView, veil] {
			view.frame = canvas.bounds
			view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
			canvas.addSubview(view)
		}
		mapView.insetsLayoutMarginsFromSafeArea = false
		canvas.onSafeAreaChange = { [unowned self] in updateMargins() }
		canvas.onResize = { [unowned self] in canvasResized() }
		mapView.registerForTraitChanges([UITraitUserInterfaceStyle.self]) { [weak self] (_: MKMapView, _) in self?.appearanceChanged() }
	}

	/// Une fiche ouverte masque la barre d'onglets. En suivant l'utilisateur, MapKit le recentre entre ses marges : la carte
	/// sauterait à chaque ouverture et fermeture si elles suivaient la zone sûre.
	///
	/// Sans ce que l'app pose elle-même au bord, MapKit garderait l'utilisateur derrière la fiche ancrée. `fit` en profite aussi.
	private func updateMargins() {
		let safeArea = canvas.safeAreaInsets
		// En se dépliant, l'iPhone Duo annonce un instant une zone sûre vide, dont la marge basse prend tout l'écran.
		if resizing != nil { largestSafeArea = .zero }
		largestSafeArea.top = max(largestSafeArea.top, safeArea.top)
		largestSafeArea.bottom = max(largestSafeArea.bottom, safeArea.bottom)
		mapView.layoutMargins = .init(
			top: max(Self.edgeMargin, largestSafeArea.top) + ownMargins.top, left: safeArea.left + ownMargins.left,
			bottom: max(Self.edgeMargin, largestSafeArea.bottom) + ownMargins.bottom, right: safeArea.right + Self.edgeMargin + ownMargins.right)
	}

	private func canvasResized() {
		resizing?.cancel()
		resizing = Task { [weak self] in
			try? await Task.sleep(for: .milliseconds(300))
			guard !Task.isCancelled, let self else { return }
			resizing = nil
			onResize()
		}
		// Les barres ont pu changer de côté : les marges de l'ancienne taille ne valent plus.
		updateMargins()
	}

	private func appearanceChanged() {
		isDark = mapView.isDark
		stops.mapAppearanceChanged()
	}

	func apply(_ style: MapStyle) {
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
		appearanceChanged()
	}

	// MARK: Caméra

	func restoreViewport() { center(on: lastViewport, animated: false) }

	/// Sans cap donné, la carte garde le sien.
	func center(on viewport: Viewport, heading: Double? = nil, animated: Bool = true) {
		guard mapView.bounds.width > 0 else { return }
		// Un suivi en cours ramènerait aussitôt la carte sur l'utilisateur.
		if mapView.userTrackingMode != .none { mapView.setUserTrackingMode(.none, animated: false) }
		let units = Viewport.mapPointsPerPoint(atZoom: viewport.zoom)
		let camera = mapView.camera.copy() as! MKMapCamera
		let current = mapView.centerCoordinate
		if let heading { camera.heading = heading }

		// `setVisibleMapRect` ajoute les marges de la carte à l'emprise demandée : répété pendant un suivi, il
		// dézoomerait à chaque fois. La caméra, elle, garde exactement son échelle.
		camera.centerCoordinateDistance *= units * MKMetersPerMapPointAtLatitude(viewport.center.latitude)
			/ (mapView.mapPointsPerPoint * MKMetersPerMapPointAtLatitude(current.latitude))

		let anchor = mapView.point(for: current)
		let (dx, dy) = (anchor.x - visibleMiddle.x, anchor.y - visibleMiddle.y)
		let heading = camera.heading * .pi / 180
		var center = MKMapPoint(viewport.center)
		center.x += (dx * cos(heading) - dy * sin(heading)) * units
		center.y += (dx * sin(heading) + dy * cos(heading)) * units
		camera.centerCoordinate = center.coordinate
		mapView.setCamera(camera, animated: animated && isNear(camera.centerCoordinate))
	}

	private func isNear(_ coordinate: CLLocationCoordinate2D) -> Bool {
		MKMapPoint(mapView.centerCoordinate).distance(to: MKMapPoint(coordinate)) <= Self.longestAnimatedMove
	}

	/// Accompagne un véhicule au zoom donné, jusqu'à `stopFollowing`. Sans cap connu, la carte garde le sien.
	func follow(_ coordinate: CLLocationCoordinate2D, zoom: Double, heading: Double?) {
		// Le zoom en cours de réglage prime sur celui d'avant.
		if pinched == nil { followedZoom = zoom }
		// Pendant un glissement, la carte avance déjà avec le véhicule, image par image.
		if !vehicles.isGliding, pinched == nil { center(on: .init(center: coordinate, zoom: zoom), heading: heading) }
	}

	func stopFollowing() { followedZoom = nil }

	func show(_ trace: JourneyTrace?) { journeyPath.show(trace, isGliding: vehicles.isGliding) }

	private func vehicleGlided(_ frame: VehicleLayer.GlideFrame) {
		journeyPath.advance(to: frame.progress)
		if let followedZoom { center(on: .init(center: frame.coordinate, zoom: followedZoom), heading: frame.heading, animated: false) }
	}

	func reveal(_ coordinate: CLLocationCoordinate2D) {
		let visible = mapView.bounds.inset(by: .init(top: 110, left: covered.left + 40, bottom: covered.bottom + 40, right: covered.right + 40))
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
		let bottom = max(Self.tabBarHeight, covered.bottom)
		let center = MKMapPoint(x: padded.midX, y: padded.midY).coordinate
		mapView.setVisibleMapRect(padded, edgePadding: .init(top: 90, left: 40, bottom: bottom, right: 40), animated: isNear(center))
	}

	var visibleCenter: CLLocationCoordinate2D { mapView.convert(visibleMiddle, toCoordinateFrom: mapView) }

	// MARK: Utilisateur

	/// Seulement une fois l'accès accordé : la carte le demanderait d'elle-même, à contretemps.
	func showUser() {
		canShowUser = true
		mapView.showsUserLocation = !isReservedToJourney
	}

	func cycleTracking() {
		let animated = mapView.userLocation.location.map { isNear($0.coordinate) } ?? true
		mapView.setUserTrackingMode(mapView.userTrackingMode == .follow ? .followWithHeading : .follow, animated: animated)
	}

	// MARK: Toucher

	@objc private func handlePinch(_ recognizer: UIPinchGestureRecognizer) {
		switch recognizer.state {
		case .began: pinched = .init(center: visibleCenter, zoom: followedZoom ?? zoom)
		case .changed:
			guard let pinched else { return }
			let zoom = (pinched.zoom + log2(recognizer.scale)).clamped(to: Self.followedZooms)
			let isFollowing = followedZoom != nil
			if isFollowing { followedZoom = zoom }
			// Un glissement en cours applique déjà ce zoom à chaque image.
			if isFollowing, vehicles.isGliding { return }
			let center = isFollowing ? vehicles.selectedCoordinate : nil
			self.center(on: .init(center: center ?? pinched.center, zoom: zoom), animated: false)
		default:
			pinched = nil
			if let followedZoom { onFollowedZoom(followedZoom) }
		}
	}

	@objc private func handleTap(_ recognizer: UITapGestureRecognizer) {
		if isReservedToJourney { return }
		let target = target(at: recognizer.location(in: mapView))
		if target != nil { UISelectionFeedbackGenerator().selectionChanged() }
		onTap(target)
	}

	private func target(at point: CGPoint) -> Target? {
		let vehicle = vehicles.nearest(to: point).flatMap { $0.distance < Self.reach ? $0 : nil }
		let nearby = [
			stops.nearest(to: point).map { (target: Target.stop(ref: $0.mark.ref, $0.mark.coordinate), distance: $0.distance) },
			lineStops.nearest(to: point).map { (target: Target.stop(ref: $0.mark.ref, $0.mark.coordinate), distance: $0.distance) },
		]
		let stop = nearby.compactMap(\.self).filter { $0.distance < Self.reach }.min { $0.distance < $1.distance }
		// Les arrêts de la course affichée passent en premier. Parmi des points, il y a toujours un véhicule plus près du
		// doigt : ils l'emportent alors dès qu'ils sont à portée.
		if let call = calls.nearest(to: point), call.distance < Self.reach {
			let closest = min(vehicle?.distance ?? .infinity, stop?.distance ?? .infinity)
			if vehicles.showsDots || call.distance <= closest + Self.advantage { return .call(stopRef: call.mark.ref, call.mark.coordinate) }
		}
		// À distance comparable, le véhicule l'emporte sur les autres arrêts : il est dessiné par-dessus.
		if let vehicle, vehicle.distance <= (stop?.distance ?? .infinity) + Self.advantage { return .vehicle(vehicle.marker) }
		return stop?.target
	}
}

extension MapController: UIGestureRecognizerDelegate {
	func gestureRecognizer(_: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith _: UIGestureRecognizer) -> Bool { true }
}

extension MapController: MKMapViewDelegate {
	func mapView(_ mapView: MKMapView, viewFor annotation: any MKAnnotation) -> MKAnnotationView? {
		(annotation as? any DrawnAnnotation)?.makeView(in: mapView)
	}

	func mapView(_: MKMapView, didAdd views: [MKAnnotationView]) {
		for view in views where view.annotation is MKUserLocation {
			view.isEnabled = false
			view.canShowCallout = false
		}
		labels.schedule()
	}

	func mapView(_: MKMapView, rendererFor overlay: any MKOverlay) -> MKOverlayRenderer {
		(overlay as? any DrawnOverlay)?.makeRenderer() ?? MKOverlayRenderer(overlay: overlay)
	}

	/// MapKit ne dit pas si c'est l'utilisateur qui déplace la carte : seuls ses gestes en cours le révèlent.
	func mapView(_ mapView: MKMapView, regionWillChangeAnimated _: Bool) {
		let gestures = mapView.subviews.first?.gestureRecognizers ?? []
		guard gestures.contains(where: { [.began, .changed, .ended].contains($0.state) }) else { return }
		isMovedByUser = true
		onUserPan()
	}

	func mapViewDidChangeVisibleRegion(_: MKMapView) {
		vehicles.cameraMoved()
		linePaths.cameraMoved()
		journeyPath.cameraMoved()
		calls.cameraMoved()
		lineStops.cameraMoved()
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
		isMovedByUser = false
		vehicles.cameraSettled()
		linePaths.cameraSettled()
		labels.layout()
		onSettle()
	}

	func mapView(_: MKMapView, didChange mode: MKUserTrackingMode, animated _: Bool) { tracking = mode }
}

private final class MapCanvasView: UIView {
	var onSafeAreaChange: () -> Void = {}
	var onResize: () -> Void = {}
	private var laidOutSize = CGSize.zero

	override func safeAreaInsetsDidChange() {
		super.safeAreaInsetsDidChange()
		onSafeAreaChange()
	}

	override func layoutSubviews() {
		super.layoutSubviews()
		guard bounds.size != laidOutSize else { return }
		defer { laidOutSize = bounds.size }
		if laidOutSize != .zero { onResize() }
	}
}

struct MapCanvas: UIViewRepresentable {
	let controller: MapController

	func makeUIView(context _: Context) -> UIView { controller.canvas }
	func updateUIView(_: UIView, context _: Context) {}
}

import MapKit
import Synchronization

/// Les véhicules ne passent pas par SwiftUI : le temps réel en déplace des centaines par seconde. Au-delà de
/// 500, leurs vues d'annotation cèdent la place à une seule couche dessinée.
final class VehicleLayer {
	nonisolated struct Style: Equatable, Sendable {
		var selectedId: String?
		var showsNumbers = false
		var labelMinimumZoom = 13.0
	}

	var style = Style() {
		didSet {
			sync()
			restyle(vehicles.values)
			labels.layout()
		}
	}

	/// Ce que le cap des véhicules emprunte à la caméra.
	fileprivate struct Camera {
		var heading = 0.0
		var bearingOpacity = 0.0
	}

	private let mapView: MKMapView
	private let labels: LabelLayout
	private var markers = Mirror<VehicleMarker>()
	private var vehicles: [String: VehicleAnnotation] = [:]
	private var dots: DotsOverlay?
	private var dotsRefresh: Task<Void, Never>?
	private var lastSeq: Int?
	private var camera = Camera()
	/// Un véhicule est sélectionné : les autres s'estompent pour le laisser ressortir.
	private var dimsOthers = false

	init(mapView: MKMapView, labels: LabelLayout) {
		self.mapView = mapView
		self.labels = labels
		mapView.register(VehicleAnnotationView.self)
	}

	func expectEverything() { markers.expectEverything() }

	func coordinate(of id: String) -> CLLocationCoordinate2D? { markers.items[id]?.coordinate }

	func apply(_ changes: Changes<VehicleMarker>) {
		markers.apply(changes)
		let moved = changes.upsert.compactMap { marker in
			vehicles[marker.id].map { (annotation: $0, coordinate: marker.coordinate) }
		}
		for marker in changes.upsert { vehicles[marker.id]?.marker = marker }
		restyle(moved.map(\.annotation))
		// Les véhicules de la nouvelle emprise, ou du nouveau filtre, n'attendent pas le prochain rafraîchissement.
		sync(redrawsDots: changes.seq != lastSeq)
		lastSeq = changes.seq

		let limit = mapView.mapPointsPerPoint * 200
		UIView.performWithoutAnimation {
			for (annotation, coordinate) in moved where MKMapPoint(annotation.coordinate).span(to: MKMapPoint(coordinate)) > limit {
				annotation.coordinate = coordinate
			}
		}
		UIView.animate(withDuration: 1, delay: 0, options: [.curveLinear, .allowUserInteraction, .beginFromCurrentState]) {
			for (annotation, coordinate) in moved where annotation.coordinate != coordinate { annotation.coordinate = coordinate }
		}
		labels.schedule()
	}

	func nearest(to point: CGPoint) -> (id: String, distance: Double)? {
		let target = MKMapPoint(mapView.convert(point, toCoordinateFrom: mapView))
		let scale = mapView.mapPointsPerPoint
		return markers.items.values
			.map { ($0.id, MKMapPoint($0.coordinate).span(to: target) / scale) }
			.min { $0.1 < $1.1 }
	}

	func cameraMoved() {
		let current = mapView.vehicleCamera
		guard abs(current.heading - camera.heading) > 0.5 || abs(current.bearingOpacity - camera.bearingOpacity) > 0.05 else { return }
		camera = current
		for annotation in vehicles.values { view(for: annotation)?.updateBearing(annotation, camera) }
	}

	func cameraSettled() { if dots != nil { drawDots() } }

	private func view(for annotation: VehicleAnnotation) -> VehicleAnnotationView? {
		mapView.view(for: annotation) as? VehicleAnnotationView
	}

	private func restyle(_ annotations: some Sequence<VehicleAnnotation>) {
		let camera = mapView.vehicleCamera
		for annotation in annotations {
			annotation.style = style
			annotation.isDimmed = dimsOthers && !annotation.isSelected
			view(for: annotation)?.configure(annotation, camera)
		}
	}

	private func sync(redrawsDots: Bool = false) {
		let dimsOthers = style.selectedId.map { markers.items[$0] != nil } ?? false
		if self.dimsOthers != dimsOthers {
			self.dimsOthers = dimsOthers
			restyle(vehicles.values)
			if let dots { mapView.renderer(for: dots)?.alpha = dotsOpacity }
		}
		let usesDots = markers.items.count > (dots == nil ? 500 : 350)
		let wanted = usesDots ? markers.items.filter { $0.key == style.selectedId } : markers.items

		let obsolete = vehicles.filter { wanted[$0.key] == nil }
		for id in obsolete.keys { vehicles[id] = nil }
		mapView.removeAnnotations(Array(obsolete.values))

		let added = wanted.values.filter { vehicles[$0.id] == nil }.map { VehicleAnnotation($0, style: style) }
		for annotation in added {
			annotation.isDimmed = dimsOthers && !annotation.isSelected
			vehicles[annotation.marker.id] = annotation
		}
		mapView.addAnnotations(added)

		if !usesDots { removeDots() } else if dots == nil || redrawsDots { drawDots() } else { scheduleDots() }
	}

	// MARK: Couche dessinée

	/// Redessiner la couche coûte cher et, à cette échelle, un déplacement d'une seconde ne se voit pas.
	private func scheduleDots() {
		guard dotsRefresh == nil else { return }
		dotsRefresh = Task { [weak self] in
			try? await Task.sleep(for: .seconds(4))
			if !Task.isCancelled { self?.drawDots() }
		}
	}

	private var dotsOpacity: Double { dimsOthers ? VehicleAnnotationView.dimmedOpacity : 1 }

	private func drawDots() {
		dotsRefresh?.cancel()
		dotsRefresh = nil
		var palette: [LineColors: (fill: CGColor, stroke: CGColor)] = [:]
		let dots = markers.items.values.map { marker in
			let colors = palette[marker.colors] ?? (marker.colors.background.cgColor, marker.colors.foreground.cgColor)
			palette[marker.colors] = colors
			return DotsOverlay.Dot(point: MKMapPoint(marker.coordinate), fill: colors.fill, stroke: colors.stroke)
		}
		let overlay = self.dots ?? DotsOverlay()
		overlay.drawing = .init(dots: dots, radius: min(7.5, max(3.5, mapView.zoom - 4)) * mapView.mapPointsPerPoint)
		if self.dots == nil {
			self.dots = overlay
			overlay.initialOpacity = dotsOpacity
			mapView.addOverlay(overlay, level: .aboveLabels)
		} else {
			mapView.renderer(for: overlay)?.setNeedsDisplay()
		}
	}

	private func removeDots() {
		guard let dots else { return }
		dotsRefresh?.cancel()
		dotsRefresh = nil
		mapView.removeOverlay(dots)
		self.dots = nil
	}
}

extension MKMapView {
	/// Vue de loin, la carte n'a pas la place de montrer le cap des véhicules.
	fileprivate var vehicleCamera: VehicleLayer.Camera { .init(heading: camera.heading, bearingOpacity: min(1, max(0, (zoom - 10) / 2))) }
}

private final class VehicleAnnotation: NSObject, DrawnAnnotation {
	fileprivate(set) var marker: VehicleMarker
	fileprivate(set) var style: VehicleLayer.Style
	fileprivate(set) var isDimmed = false
	@objc dynamic var coordinate: CLLocationCoordinate2D

	var isSelected: Bool { marker.id == style.selectedId }

	init(_ marker: VehicleMarker, style: VehicleLayer.Style) {
		self.marker = marker
		self.style = style
		coordinate = marker.coordinate
	}

	func makeView(in mapView: MKMapView) -> MKAnnotationView {
		let view = mapView.dequeue(VehicleAnnotationView.self, for: self)
		view.configure(self, mapView.vehicleCamera)
		return view
	}
}

final class VehicleAnnotationView: LabeledAnnotationView {
	static let size = CGSize(width: 44, height: 44)
	static let dotSize = CGSize(width: 24, height: 24)
	static let dimmedOpacity = 0.45

	private let glowLayer = CALayer()
	private let bearingLayer = CALayer()
	private let dotLayer = CALayer()

	override init(annotation: (any MKAnnotation)?, reuseIdentifier: String?) {
		super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
		frame.size = Self.size
		for layer in [glowLayer, bearingLayer, dotLayer] {
			layer.position = .init(x: bounds.midX, y: bounds.midY)
			addLayerBelowLabel(layer)
		}
	}

	fileprivate func configure(_ annotation: VehicleAnnotation, _ camera: VehicleLayer.Camera) {
		let (marker, isSelected) = (annotation.marker, annotation.isSelected)
		glowLayer.show(isSelected ? .glow(marker.colors) : nil)
		bearingLayer.show(marker.position.bearing == nil ? nil : .bearing(marker.colors, isSelected: isSelected))
		dotLayer.show(.vehicle(marker.colors, isSelected: isSelected))
		updateBearing(annotation, camera)
		let opacity = annotation.isDimmed ? Self.dimmedOpacity : 1
		if alpha != opacity { UIView.animate(withDuration: 0.25, delay: 0, options: .beginFromCurrentState) { self.alpha = opacity } }
		zPriority = isSelected ? .max : .init(600 + marker.rank)
		labelPriority = isSelected ? 2000 : 1000 + marker.rank
		labelMinimumZoom = isSelected ? 0 : annotation.style.labelMinimumZoom

		let text = [marker.lineNumber, annotation.style.showsNumbers ? marker.vehicleNumber.map { "n°\($0)" } : nil]
			.compactMap { $0 }.joined(separator: " | ")
		let label = text.isEmpty ? nil : MarkerImage.tag(text, marker.colors, opacity: 0.8).image
		setLabel(label, at: .init(x: bounds.midX - (label?.size.width ?? 0) / 2, y: isSelected ? 36 : 34))
	}

	fileprivate func updateBearing(_ annotation: VehicleAnnotation, _ camera: VehicleLayer.Camera) {
		bearingLayer.opacity = annotation.isSelected ? 1 : Float(camera.bearingOpacity)
		guard let bearing = annotation.marker.position.bearing else { return }
		bearingLayer.transform = CATransform3DMakeRotation((bearing - camera.heading) * .pi / 180, 0, 0, 1)
	}
}

extension CALayer {
	fileprivate func show(_ marker: MarkerImage?) {
		let image = marker?.image
		contents = image?.cgImage
		if let image { bounds.size = image.size }
	}
}

/// Tous les véhicules en une seule couche. À l'échelle d'une région, ils sont des milliers : autant de vues
/// d'annotation figeraient la carte.
private nonisolated final class DotsOverlay: NSObject, DrawnOverlay, @unchecked Sendable {
	struct Dot: Sendable {
		let point: MKMapPoint
		let fill: CGColor
		let stroke: CGColor
	}

	struct Drawing: Sendable {
		var dots: [Dot] = []
		var radius = 0.0
	}

	let coordinate = CLLocationCoordinate2D(latitude: 0, longitude: 0)
	let boundingMapRect = MKMapRect.world
	private let state = Mutex(Drawing())
	/// Celle du rendu à sa création ; il porte ensuite la sienne.
	@MainActor var initialOpacity = 1.0

	var drawing: Drawing {
		get { state.withLock { $0 } }
		set { state.withLock { $0 = newValue } }
	}

	@MainActor func makeRenderer() -> MKOverlayRenderer {
		let renderer = DotsRenderer(overlay: self)
		renderer.alpha = initialOpacity
		return renderer
	}
}

private nonisolated final class DotsRenderer: MKOverlayRenderer, @unchecked Sendable {
	override func draw(_ mapRect: MKMapRect, zoomScale _: MKZoomScale, in context: CGContext) {
		guard let drawing = (overlay as? DotsOverlay)?.drawing else { return }
		let outer = drawing.radius
		let area = mapRect.insetBy(dx: -outer, dy: -outer)
		for dot in drawing.dots where area.contains(dot.point) {
			let center = point(for: dot.point)
			for (color, radius) in [(dot.stroke, outer), (dot.fill, outer * 0.7)] {
				context.setFillColor(color)
				context.fillEllipse(in: .init(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2))
			}
		}
	}
}

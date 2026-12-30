import MapKit

/// Les véhicules ne passent pas par SwiftUI : le temps réel en déplace des centaines par seconde.
final class VehicleLayer {
	nonisolated struct Style: Equatable, Sendable {
		var selectedId: String?
		var showsNumbers = false
		var labelMinimumZoom = 13.0
		var showsOnlySelected = false
	}

	var style = Style() {
		didSet {
			sync()
			restyle(vehicles.all)
			labels.layout()
		}
	}

	fileprivate struct Appearance {
		let style: Style
		let dimsOthers: Bool
	}

	fileprivate struct Camera {
		var heading = 0.0
		var bearingOpacity = 0.0
	}

	private static let glideDuration = 1.5
	private static let dotsHandover = Duration.milliseconds(400)

	var path: JourneyPath?
	struct GlideFrame {
		let coordinate: CLLocationCoordinate2D
		let heading: Double?
		/// Part du tracé parcourue. Absente à la dernière image.
		let progress: Double?
	}

	var onGlide: (GlideFrame) -> Void = { _ in }
	var isGliding: Bool { clock.isRunning }
	var selectedCoordinate: CLLocationCoordinate2D? { style.selectedId.flatMap { vehicles[$0]?.coordinate } }
	var showsDots: Bool { dots.isShown }
	var onDotsChange: (Bool) -> Void = { _ in }
	private let clock = FrameClock()
	private var glideEnd: CLLocationCoordinate2D?

	private let mapView: MKMapView
	private let labels: LabelLayout
	private var markers = Mirror<VehicleMarker>()
	private let vehicles: AnnotationSet<VehicleAnnotation>
	private let dots: VehicleDots
	private var handover: Task<Void, Never>?
	private var lastSeq: Int?
	private var camera = Camera()
	private var dimsOthers = false
	private var appearance: Appearance { .init(style: style, dimsOthers: dimsOthers) }

	init(mapView: MKMapView, labels: LabelLayout) {
		self.mapView = mapView
		self.labels = labels
		vehicles = .init(mapView: mapView)
		dots = VehicleDots(mapView: mapView)
		mapView.register(VehicleAnnotationView.self)
	}

	func apply(_ changes: Changes<VehicleMarker>) {
		markers.apply(changes)
		var moved = changes.upsert.compactMap { marker in
			vehicles[marker.id].map { (annotation: $0, coordinate: marker.coordinate) }
		}
		let bearing = style.selectedId.flatMap { vehicles[$0]?.shownBearing }
		for marker in changes.upsert { vehicles[marker.id]?.marker = marker }
		if let index = moved.firstIndex(where: \.annotation.isSelected), glide(moved[index].annotation, to: moved[index].coordinate, from: bearing) {
			let (annotation, _) = moved.remove(at: index)
			restyle([annotation])
		}
		restyle(moved.map(\.annotation))
		sync(redrawsDots: changes.seq != lastSeq && !(changes.upsert.isEmpty && changes.remove.isEmpty))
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

	private func glide(_ annotation: VehicleAnnotation, to end: CLLocationCoordinate2D, from bearing: Double?) -> Bool {
		if clock.isRunning, end == glideEnd { return true }
		clock.stop()
		annotation.glidingBearing = nil
		guard let glide = path?.glide(from: annotation.coordinate, to: end) else { return false }
		glideEnd = end
		let target = annotation.marker.position.bearing
		annotation.glidingBearing = bearing
		clock.run(for: Self.glideDuration) { [weak self, weak annotation] share in
			guard let self, let annotation, vehicles[annotation.marker.id] === annotation else {
				self?.clock.stop()
				return
			}
			let heading = target.map { target in
				guard let bearing else { return target }
				return bearing + (target - bearing).remainder(dividingBy: 360) * share
			}
			annotation.coordinate = share < 1 ? glide.coordinate(at: share) : end
			annotation.glidingBearing = share < 1 ? heading : nil
			if annotation.isSelected {
				onGlide(.init(coordinate: annotation.coordinate, heading: heading, progress: share < 1 ? glide.progress(at: share) : nil))
			}
			view(for: annotation)?.updateBearing(annotation, mapView.vehicleCamera)
			labels.schedule()
		}
		return true
	}

	func nearest(to point: CGPoint) -> (marker: VehicleMarker, distance: Double)? {
		let target = MKMapPoint(mapView.convert(point, toCoordinateFrom: mapView))
		let scale = mapView.mapPointsPerPoint
		return markers.items.values
			.map { ($0, MKMapPoint($0.coordinate).span(to: target) / scale) }
			.min { $0.1 < $1.1 }
	}

	func cameraMoved() {
		let current = mapView.vehicleCamera
		guard abs(current.heading - camera.heading) > 0.5 || abs(current.bearingOpacity - camera.bearingOpacity) > 0.05 else { return }
		camera = current
		for annotation in vehicles.all { view(for: annotation)?.updateBearing(annotation, camera) }
	}

	func cameraSettled() { dots.redraw() }

	private func view(for annotation: VehicleAnnotation) -> VehicleAnnotationView? {
		mapView.view(for: annotation) as? VehicleAnnotationView
	}

	private func restyle(_ annotations: some Sequence<VehicleAnnotation>) {
		let (appearance, camera) = (appearance, mapView.vehicleCamera)
		for annotation in annotations {
			annotation.appearance = appearance
			view(for: annotation)?.configure(annotation, camera)
		}
	}

	private func sync(redrawsDots: Bool = false) {
		let dimsOthers = style.selectedId.map { markers.items[$0] != nil } ?? false
		if self.dimsOthers != dimsOthers {
			self.dimsOthers = dimsOthers
			restyle(vehicles.all)
			dots.opacity = dimsOthers ? VehicleAnnotationView.dimmedOpacity : 1
		}
		let showedDots = showsDots
		let limit = dimsOthers && mapView.zoom < style.labelMinimumZoom ? (leave: 120, enter: 180) : (leave: 350, enter: 500)
		let usesDots = !style.showsOnlySelected && markers.items.count > (showedDots ? limit.leave : limit.enter)
		if !usesDots { endHandover() } else if !showedDots { startHandover() }
		let wanted = usesDots || style.showsOnlySelected
			? markers.items.filter { $0.key == style.selectedId || (handover != nil && vehicles[$0.key] != nil) } : markers.items

		let appearance = appearance
		vehicles.show(wanted) { VehicleAnnotation($0, appearance) }

		if usesDots { dots.show(markers.items, immediately: redrawsDots) } else { dots.hide() }
		if showsDots != showedDots { onDotsChange(showsDots) }
	}

	private func startHandover() {
		handover?.cancel()
		handover = Task { [weak self] in
			try? await Task.sleep(for: Self.dotsHandover)
			guard !Task.isCancelled, let self else { return }
			handover = nil
			sync()
		}
	}

	private func endHandover() {
		handover?.cancel()
		handover = nil
	}
}

extension MKMapView {
	fileprivate var vehicleCamera: VehicleLayer.Camera { .init(heading: shownHeading, bearingOpacity: min(1, max(0, (zoom - 10) / 2))) }
}

private final class VehicleAnnotation: NSObject, DrawnAnnotation {
	fileprivate(set) var marker: VehicleMarker
	fileprivate(set) var appearance: VehicleLayer.Appearance
	@objc dynamic var coordinate: CLLocationCoordinate2D

	fileprivate var glidingBearing: Double?
	fileprivate var shownBearing: Double? { glidingBearing ?? marker.position.bearing }

	var isSelected: Bool { marker.id == appearance.style.selectedId }
	var isDimmed: Bool { appearance.dimsOthers && !isSelected }

	init(_ marker: VehicleMarker, _ appearance: VehicleLayer.Appearance) {
		self.marker = marker
		self.appearance = appearance
		coordinate = marker.coordinate
	}

	func makeView(in mapView: MKMapView) -> MKAnnotationView {
		let view = mapView.dequeue(VehicleAnnotationView.self, for: self)
		view.configure(self, mapView.vehicleCamera)
		return view
	}
}

private final class VehicleAnnotationView: LabeledAnnotationView {
	static let dimmedOpacity = 0.45

	private let glowLayer = CALayer()
	private let bearingLayer = CALayer()
	private let dotLayer = CALayer()

	override init(annotation: (any MKAnnotation)?, reuseIdentifier: String?) {
		super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
		frame.size = VehicleDrawing.size
		for layer in [glowLayer, bearingLayer, dotLayer] {
			layer.position = .init(x: bounds.midX, y: bounds.midY)
			addLayerBelowLabel(layer)
		}
	}

	fileprivate func configure(_ annotation: VehicleAnnotation, _ camera: VehicleLayer.Camera) {
		let (marker, isSelected) = (annotation.marker, annotation.isSelected)
		glowLayer.show(isSelected ? .glow(marker.colors) : nil)
		bearingLayer.show(marker.position.bearing == nil ? nil : .bearing(marker.colors, isSelected: isSelected))
		dotLayer.show(.disc(marker.colors, isSelected: isSelected))
		updateBearing(annotation, camera)
		let opacity = annotation.isDimmed ? Self.dimmedOpacity : 1
		if alpha != opacity { UIView.animate(withDuration: 0.25, delay: 0, options: .beginFromCurrentState) { self.alpha = opacity } }
		rank = isSelected ? .selectedVehicle : .vehicle(marker.rank)
		labelMinimumZoom = annotation.appearance.style.labelMinimumZoom

		let text = [marker.lineNumber, annotation.appearance.style.showsNumbers ? marker.vehicleNumber.map { String(localized: "n°\($0)") } : nil]
			.compactMap { $0 }.joined(separator: " | ")
		let label = text.isEmpty ? nil : TagDrawing(text: text, colors: marker.colors, opacity: 0.8).image
		setLabel(label, at: .init(x: bounds.midX - (label?.size.width ?? 0) / 2, y: isSelected ? 36 : 34))
	}

	fileprivate func updateBearing(_ annotation: VehicleAnnotation, _ camera: VehicleLayer.Camera) {
		bearingLayer.opacity = annotation.isSelected ? 1 : Float(camera.bearingOpacity)
		guard let bearing = annotation.shownBearing else { return }
		bearingLayer.transform = CATransform3DMakeRotation((bearing - camera.heading) * .pi / 180, 0, 0, 1)
	}
}

extension CALayer {
	fileprivate func show(_ drawing: VehicleDrawing?) {
		let image = drawing?.image
		contents = image?.cgImage
		if let image { bounds.size = image.size }
	}
}

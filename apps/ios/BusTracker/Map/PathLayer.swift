import MapKit

nonisolated protocol DrawnOverlay: MKOverlay {
	@MainActor func makeRenderer() -> MKOverlayRenderer
}

nonisolated struct JourneyTrace: Equatable, Sendable {
	let path: JourneyPath
	let colors: LineColors
	/// Part du tracé déjà parcourue, de 0 à 1.
	let progress: Double
}

nonisolated struct LineTrace: Equatable, Sendable {
	let colors: LineColors
	let segments: [[CLLocationCoordinate2D]]
}

nonisolated struct CallMark: Equatable, Sendable {
	let order: Int
	let name: String
	let coordinate: CLLocationCoordinate2D
	let colors: LineColors
	let kind: Journey.CallKind
}

final class PathLayer {
	private let mapView: MKMapView
	private let labels: LabelLayout
	private var journey: JourneyTrace?
	private var journeyOverlays: [PathOverlay] = []
	private var lineOverlays: [LineOverlay] = []
	private var calls: [CallAnnotation] = []

	init(mapView: MKMapView, labels: LabelLayout) {
		self.mapView = mapView
		self.labels = labels
		mapView.register(CallAnnotationView.self)
	}

	func show(_ trace: JourneyTrace?) {
		defer { journey = trace }
		if let trace, trace.path == journey?.path, trace.colors == journey?.colors {
			for overlay in journeyOverlays {
				overlay.progress = trace.progress
				guard let renderer = mapView.renderer(for: overlay) as? MKPolylineRenderer else { continue }
				overlay.applyProgress(to: renderer)
				renderer.setNeedsDisplay()
			}
			return
		}
		mapView.removeOverlays(journeyOverlays)
		journeyOverlays = trace.map { PathOverlay.overlays(for: $0) } ?? []
		mapView.addOverlays(journeyOverlays, level: .aboveRoads)
	}

	func show(_ marks: [CallMark]) {
		mapView.removeAnnotations(calls)
		calls = marks.map { CallAnnotation($0) }
		mapView.addAnnotations(calls)
		labels.schedule()
	}

	func show(_ lines: [LineTrace]) {
		mapView.removeOverlays(lineOverlays)
		lineOverlays = lines.flatMap { LineOverlay.overlays(for: $0) }
		mapView.addOverlays(lineOverlays, level: .aboveRoads)
	}
}

/// Un trait du tracé d'une course. Chaque portion en superpose plusieurs : un liseré, puis sa couleur.
private final class PathOverlay: MKPolyline, DrawnOverlay {
	private enum Portion { case past, future, cancelled }

	private struct Stroke {
		let portion: Portion
		let color: UIColor
		let width: CGFloat
		var alpha: CGFloat = 1
		var dash: [NSNumber]?
	}

	private var stroke: Stroke!
	fileprivate var progress = 0.0

	private convenience init(_ coordinates: [CLLocationCoordinate2D], _ stroke: Stroke, progress: Double = 0) {
		self.init(coordinates: coordinates, count: coordinates.count)
		self.stroke = stroke
		self.progress = progress
	}

	static func overlays(for trace: JourneyTrace) -> [PathOverlay] {
		let (fill, casing) = (trace.colors.background, trace.colors.foreground)
		let cancelled = [
			Stroke(portion: .cancelled, color: .ink, width: 7, alpha: 0.3),
			Stroke(portion: .cancelled, color: UIColor(hex: "FACC15")!, width: 5),
			Stroke(portion: .cancelled, color: .ink, width: 5, dash: [5, 7]),
		]
		let traveled = [
			Stroke(portion: .past, color: casing, width: 7, alpha: 0.3),
			Stroke(portion: .past, color: fill, width: 4.5, alpha: 0.3),
			Stroke(portion: .future, color: casing, width: 7),
			Stroke(portion: .future, color: fill, width: 4.5),
		]
		return trace.path.cancelled.flatMap { segment in cancelled.map { PathOverlay(segment, $0) } }
			+ traveled.map { PathOverlay(trace.path.coordinates, $0, progress: trace.progress) }
	}

	func makeRenderer() -> MKOverlayRenderer {
		let renderer = MKPolylineRenderer(polyline: self)
		renderer.strokeColor = stroke.color
		renderer.lineWidth = stroke.width
		renderer.alpha = stroke.alpha
		renderer.lineDashPattern = stroke.dash
		renderer.lineCap = stroke.dash == nil ? .round : .butt
		renderer.lineJoin = .round
		applyProgress(to: renderer)
		return renderer
	}

	fileprivate func applyProgress(to renderer: MKPolylineRenderer) {
		switch stroke.portion {
		case .past: renderer.strokeEnd = progress
		case .future: renderer.strokeStart = progress
		case .cancelled: break
		}
	}
}

private final class LineOverlay: MKMultiPolyline, DrawnOverlay {
	private var color = UIColor.ink
	private var width: CGFloat = 0

	static func overlays(for line: LineTrace) -> [LineOverlay] {
		let polylines = line.segments.map { MKPolyline(coordinates: $0, count: $0.count) }
		return [(line.colors.foreground, 6.0), (line.colors.background, 4.0)].map { color, width in
			let overlay = LineOverlay(polylines)
			overlay.color = color
			overlay.width = width
			return overlay
		}
	}

	func makeRenderer() -> MKOverlayRenderer {
		let renderer = MKMultiPolylineRenderer(multiPolyline: self)
		renderer.strokeColor = color
		renderer.lineWidth = width
		renderer.lineCap = .round
		renderer.lineJoin = .round
		return renderer
	}
}

private final class CallAnnotation: NSObject, DrawnAnnotation {
	private let mark: CallMark
	var coordinate: CLLocationCoordinate2D { mark.coordinate }

	init(_ mark: CallMark) { self.mark = mark }

	func makeView(in mapView: MKMapView) -> MKAnnotationView {
		let view = mapView.dequeue(CallAnnotationView.self, for: self)
		view.configure(mark)
		return view
	}
}

final class CallAnnotationView: LabeledAnnotationView {
	static let size = CGSize(width: 14, height: 14)

	private let dotLayer = CALayer()

	override init(annotation: (any MKAnnotation)?, reuseIdentifier: String?) {
		super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
		frame.size = Self.size
		dotLayer.frame = bounds
		addLayerBelowLabel(dotLayer)
		zPriority = .init(500)
		labelMinimumZoom = 11
	}

	func configure(_ mark: CallMark) {
		dotLayer.contents = MarkerImage.call(mark.colors, mark.kind).image.cgImage
		labelPriority = 1500 - Float(mark.order)
		setLabel(MarkerImage.tag(mark.name, mark.colors, opacity: mark.kind == .skipped ? 0.4 : 0.8).image, at: .init(x: 17, y: -1))
	}
}

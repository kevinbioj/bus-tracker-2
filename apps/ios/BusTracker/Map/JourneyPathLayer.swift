import MapKit

nonisolated struct JourneyTrace: Equatable, Sendable {
	let path: JourneyPath
	let colors: LineColors
	/// Part du tracé déjà parcourue, de 0 à 1.
	let progress: Double
}

final class JourneyPathLayer {
	private let mapView: MKMapView
	private var trace: JourneyTrace?
	private var overlays: [PathOverlay] = []

	init(mapView: MKMapView) { self.mapView = mapView }

	/// `isGliding` : le véhicule n'est pas encore au bout de ce qu'il a parcouru, `advance` y mènera.
	func show(_ trace: JourneyTrace?, isGliding: Bool) {
		defer { self.trace = trace }
		if let trace, trace.path == self.trace?.path, trace.colors == self.trace?.colors {
			if !isGliding { mark(trace.progress) }
			return
		}
		mapView.removeOverlays(overlays)
		overlays = trace.map { PathOverlay.overlays(for: $0) } ?? []
		mapView.addOverlays(overlays, level: .aboveRoads)
	}

	/// Sans valeur, le véhicule est arrivé.
	func advance(to progress: Double?) {
		if let progress = progress ?? trace?.progress { mark(progress) }
	}

	private func mark(_ progress: Double) {
		for overlay in overlays where overlay.progress != progress {
			overlay.progress = progress
			guard let renderer = mapView.renderer(for: overlay) as? MKPolylineRenderer else { continue }
			overlay.applyProgress(to: renderer)
			renderer.setNeedsDisplay()
		}
	}
}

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

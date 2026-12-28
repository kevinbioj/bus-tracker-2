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
	private var cancelled: [PathOverlay] = []
	private var stripes: StripesOverlay?
	private var traveled: [PathOverlay] = []
	private var overlays: [any MKOverlay] { cancelled + (stripes.map { [$0] } ?? []) + traveled }

	/// Par-dessus les points des véhicules, qui le noieraient. Sinon, sous les noms de rues.
	var isAboveDots = false {
		didSet {
			guard isAboveDots != oldValue, let trace else { return }
			let previous = overlays
			draw(trace, progress: traveled.first?.progress ?? trace.progress)
			// Le temps que le nouveau tracé s'affiche : retiré aussitôt, l'ancien laisserait la carte clignoter.
			Task {
				try? await Task.sleep(for: .milliseconds(150))
				mapView.removeOverlays(previous)
			}
		}
	}

	init(mapView: MKMapView) { self.mapView = mapView }

	/// `isGliding` : le véhicule n'est pas encore au bout de ce qu'il a parcouru, `advance` y mènera.
	func show(_ trace: JourneyTrace?, isGliding: Bool) {
		defer { self.trace = trace }
		if let trace, trace.path == self.trace?.path, trace.colors == self.trace?.colors {
			if !isGliding { mark(trace.progress) }
			return
		}
		mapView.removeOverlays(overlays)
		draw(trace, progress: trace?.progress ?? 0)
	}

	private func draw(_ trace: JourneyTrace?, progress: Double) {
		cancelled = trace.map { PathOverlay.cancelled(for: $0) } ?? []
		stripes = cancelled.isEmpty ? nil : trace.map { .init($0.path.cancelled, scale: StripesOverlay.scale(for: mapView)) }
		traveled = trace.map { PathOverlay.traveled(for: $0, progress: progress) } ?? []
		mapView.addOverlays(overlays, level: isAboveDots ? .aboveLabels : .aboveRoads)
	}

	/// Les bandes gardent leur longueur à l'écran, à peu de chose près : par paliers, elles ne défilent pas pendant un zoom.
	func cameraMoved() {
		guard let trace, let previous = stripes, let ribbon = cancelled.last else { return }
		let scale = StripesOverlay.scale(for: mapView)
		guard scale != previous.scale else { return }
		let stripes = StripesOverlay(trace.path.cancelled, scale: scale)
		self.stripes = stripes
		mapView.insertOverlay(stripes, above: ribbon)
		mapView.removeOverlay(previous)
	}

	/// Sans valeur, le véhicule est arrivé.
	func advance(to progress: Double?) {
		if let progress = progress ?? trace?.progress { mark(progress) }
	}

	private func mark(_ progress: Double) {
		for overlay in traveled where overlay.progress != progress {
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
	}

	private var stroke: Stroke!
	fileprivate var progress = 0.0

	private convenience init(_ coordinates: [CLLocationCoordinate2D], _ stroke: Stroke, progress: Double = 0) {
		self.init(coordinates: coordinates, count: coordinates.count)
		self.stroke = stroke
		self.progress = progress
	}

	static func cancelled(for trace: JourneyTrace) -> [PathOverlay] {
		let strokes = [
			Stroke(portion: .cancelled, color: .ink, width: StripesOverlay.width + 2, alpha: 0.3),
			Stroke(portion: .cancelled, color: UIColor(hex: "FACC15")!, width: StripesOverlay.width),
		]
		return trace.path.cancelled.flatMap { segment in strokes.map { PathOverlay(segment, $0) } }
	}

	static func traveled(for trace: JourneyTrace, progress: Double) -> [PathOverlay] {
		let (fill, casing) = (trace.colors.background, trace.colors.foreground)
		let strokes = [
			Stroke(portion: .past, color: casing, width: 7, alpha: 0.3),
			Stroke(portion: .past, color: fill, width: 4.5, alpha: 0.3),
			Stroke(portion: .future, color: casing, width: 7),
			Stroke(portion: .future, color: fill, width: 4.5),
		]
		return strokes.map { PathOverlay(trace.path.coordinates, $0, progress: progress) }
	}

	func makeRenderer() -> MKOverlayRenderer {
		let renderer = MKPolylineRenderer(polyline: self)
		renderer.strokeColor = stroke.color
		renderer.lineWidth = stroke.width
		renderer.alpha = stroke.alpha
		renderer.lineCap = .round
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

/// Bandes noires des portions abandonnées, façon balisage de chantier. Chacune est un trait plein : entre deux niveaux de
/// zoom, MapKit étire un `lineDashPattern` en largeur aussi, et les bandes débordaient du ruban.
private final class StripesOverlay: MKMultiPolyline, DrawnOverlay {
	static let width = 5.0
	private static let length = 5.0
	private static let gap = 7.0
	/// Un très long détour vu de près en compterait des dizaines de milliers.
	private static let maximumCount = 4000.0

	/// Points de la carte par point de l'écran.
	private(set) var scale = 1.0

	convenience init(_ segments: [[CLLocationCoordinate2D]], scale: Double) {
		self.init(segments.flatMap { Self.stripes(along: $0.map(MKMapPoint.init), scale: scale) })
		self.scale = scale
	}

	/// Par paliers d'un demi-niveau de zoom.
	static func scale(for mapView: MKMapView) -> Double { exp2((log2(mapView.mapPointsPerPoint) * 2).rounded() / 2) }

	private static func stripes(along points: [MKMapPoint], scale: Double) -> [MKPolyline] {
		let total = zip(points, points.dropFirst()).reduce(0) { $0 + $1.0.span(to: $1.1) }
		let scale = max(scale, total / ((length + gap) * maximumCount))
		var stripes: [MKPolyline] = []
		var stripe: [MKMapPoint] = []
		var isStriped = false
		// Le ruban commence et finit sur du jaune.
		var remaining = gap / 2 * scale
		for (start, end) in zip(points, points.dropFirst()) {
			let span = start.span(to: end)
			var distance = 0.0
			while span - distance > remaining {
				distance += remaining
				let share = distance / span
				let point = MKMapPoint(x: start.x + (end.x - start.x) * share, y: start.y + (end.y - start.y) * share)
				if isStriped { stripes.append(.init(points: stripe + [point], count: stripe.count + 1)) }
				stripe = [point]
				isStriped.toggle()
				remaining = (isStriped ? length : gap) * scale
			}
			remaining -= span - distance
			if isStriped { stripe.append(end) }
		}
		return stripes
	}

	func makeRenderer() -> MKOverlayRenderer {
		let renderer = MKMultiPolylineRenderer(multiPolyline: self)
		renderer.strokeColor = .ink
		renderer.lineWidth = Self.width
		renderer.lineCap = .butt
		renderer.lineJoin = .round
		return renderer
	}
}

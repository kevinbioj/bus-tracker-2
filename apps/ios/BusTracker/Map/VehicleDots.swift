import MapKit
import Synchronization

/// Tous les véhicules en une seule couche. À l'échelle d'une région, ils sont des milliers : autant de vues
/// d'annotation figeraient la carte.
final class VehicleDots {
	private let mapView: MKMapView
	private var markers: [String: VehicleMarker] = [:]
	private var overlay: DotsOverlay?
	private var refresh: Task<Void, Never>?

	var isShown: Bool { overlay != nil }
	var opacity = 1.0 {
		didSet {
			guard let overlay else { return }
			overlay.initialOpacity = opacity
			mapView.renderer(for: overlay)?.alpha = opacity
		}
	}

	init(mapView: MKMapView) { self.mapView = mapView }

	func show(_ markers: [String: VehicleMarker], immediately: Bool) {
		self.markers = markers
		if overlay == nil || immediately { draw() } else { scheduleDraw() }
	}

	func redraw() { if isShown { draw() } }

	func hide() {
		guard let overlay else { return }
		refresh?.cancel()
		refresh = nil
		mapView.removeOverlay(overlay)
		self.overlay = nil
		markers = [:]
	}

	/// Redessiner la couche coûte cher et, à cette échelle, un déplacement d'une seconde ne se voit pas.
	private func scheduleDraw() {
		guard refresh == nil else { return }
		refresh = Task { [weak self] in
			try? await Task.sleep(for: .seconds(4))
			if !Task.isCancelled { self?.draw() }
		}
	}

	private func draw() {
		refresh?.cancel()
		refresh = nil
		var palette: [LineColors: (fill: CGColor, stroke: CGColor)] = [:]
		let dots = markers.values.map { marker in
			let colors = palette[marker.colors] ?? (marker.colors.background.cgColor, marker.colors.foreground.cgColor)
			palette[marker.colors] = colors
			return DotsOverlay.Dot(point: MKMapPoint(marker.coordinate), fill: colors.fill, stroke: colors.stroke)
		}
		let radius = min(7.5, max(3.5, mapView.zoom - 4)) * mapView.mapPointsPerPoint
		if let overlay {
			overlay.drawing = .init(dots: dots, radius: radius)
			mapView.renderer(for: overlay)?.setNeedsDisplay()
		} else {
			let overlay = DotsOverlay()
			overlay.drawing = .init(dots: dots, radius: radius)
			overlay.initialOpacity = opacity
			self.overlay = overlay
			mapView.addOverlay(overlay, level: .aboveLabels)
		}
	}
}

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

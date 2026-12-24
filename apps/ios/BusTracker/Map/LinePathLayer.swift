import MapKit

nonisolated struct LineTrace: Equatable, Sendable {
	let colors: LineColors
	let segments: [[CLLocationCoordinate2D]]
}

final class LinePathLayer {
	private let mapView: MKMapView
	private var bundle: [BundledLine] = []
	private var overlays: [LineOverlay] = []
	/// Points de la carte par point de l'écran, au moment du dernier dessin.
	private var scale = 1.0
	private var bundling: Task<Void, Never>?

	init(mapView: MKMapView) { self.mapView = mapView }

	func show(_ lines: [LineTrace]) {
		bundling?.cancel()
		guard !lines.isEmpty else {
			bundle = []
			return draw()
		}
		bundling = Task {
			let paths = await Self.bundle(lines)
			if Task.isCancelled { return }
			bundle = zip(lines, paths).map { .init(colors: $0.colors, paths: $1) }
			draw()
		}
	}

	@concurrent private nonisolated static func bundle(_ lines: [LineTrace]) async -> [[BundledPath]] {
		LineBundle.paths(for: lines.map(\.segments))
	}

	func cameraMoved() { rescale(threshold: 0.2) }
	func cameraSettled() { rescale(threshold: 0.01) }

	private func rescale(threshold: Double) {
		guard abs(log2(mapView.mapPointsPerPoint / scale)) > threshold else { return }
		if bundle.contains(where: { $0.paths.contains(where: \.isShifted) }) { draw() }
	}

	private func draw() {
		scale = mapView.mapPointsPerPoint
		let previous = overlays
		overlays = LineOverlay.overlays(for: bundle, scale: scale)
		mapView.addOverlays(overlays, level: .aboveRoads)
		guard !overlays.isEmpty else { return mapView.removeOverlays(previous) }
		// Le temps que les nouveaux tracés s'affichent : retirés aussitôt, les anciens laisseraient la carte clignoter.
		Task {
			try? await Task.sleep(for: .milliseconds(150))
			mapView.removeOverlays(previous)
		}
	}
}

private struct BundledLine {
	let colors: LineColors
	let paths: [BundledPath]
}

private final class LineOverlay: MKMultiPolyline, DrawnOverlay {
	private static let width = 4.0
	private static let casingWidth = 6.0

	private var color = UIColor.ink
	private var lineWidth = 0.0

	/// Tous les liserés passent sous tous les traits : sur un tronc commun, celui d'une ligne recouvrirait sa voisine.
	static func overlays(for lines: [BundledLine], scale: Double) -> [LineOverlay] {
		let drawn = lines.map { line in
			let polylines = line.paths.map { path in
				let points = path.points(spacing: width * scale, tolerance: scale / 2)
				return MKPolyline(points: points, count: points.count)
			}
			return (colors: line.colors, polylines: polylines)
		}
		return drawn.map { overlay($0.polylines, $0.colors.foreground, casingWidth) }
			+ drawn.map { overlay($0.polylines, $0.colors.background, width) }
	}

	private static func overlay(_ polylines: [MKPolyline], _ color: UIColor, _ lineWidth: Double) -> LineOverlay {
		let overlay = LineOverlay(polylines)
		overlay.color = color
		overlay.lineWidth = lineWidth
		return overlay
	}

	func makeRenderer() -> MKOverlayRenderer {
		let renderer = MKMultiPolylineRenderer(multiPolyline: self)
		renderer.strokeColor = color
		renderer.lineWidth = lineWidth
		renderer.lineCap = .round
		renderer.lineJoin = .round
		return renderer
	}
}

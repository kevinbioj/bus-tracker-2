import MapKit

nonisolated struct LineTrace: Equatable, Sendable {
	let lineId: Int
	let colors: LineColors
	let segments: [[CLLocationCoordinate2D]]
}

nonisolated struct LineStop: Equatable, Sendable {
	let lineId: Int
	let ref: String
	let name: String
	let colors: LineColors
	let platforms: [CLLocationCoordinate2D]
	let labelMinimumZoom: Double
	let isSelected: Bool
}

private struct StopAnchor {
	let point: SIMD2<Double>
	var stops: [LineStop]
}

extension LineColors {
	fileprivate static func shared(by colors: [LineColors]) -> LineColors {
		guard colors.count > 1, let first = colors.first else { return colors.first ?? .init() }
		let text = colors.allSatisfy { $0.foreground == first.foreground } ? first.text ?? "FFFFFF" : "FFFFFF"
		return .init(fill: UIColor(hex: text)?.isDark == true ? "FFFFFF" : nil, text: text)
	}
}

final class LinePathLayer {
	private let mapView: MKMapView
	private var bundle: [BundledLine] = []
	private var overlays: [LineOverlay] = []
	private var scale = 1.0
	private var bundling: Task<Void, Never>?
	private var stops: [LineStop] = []
	private var anchors: [String: [StopAnchor]] = [:]
	private let stopLayer: PathStopLayer

	/// Les deux quais d'un arrêt n'y font qu'un point, sauf si la ligne change de rue d'un sens à l'autre.
	private static let platformDistance = 100.0
	private static let sharedPathDistance = 25.0
	private static let stopDistance = 150.0

	init(mapView: MKMapView, stopLayer: PathStopLayer) {
		self.mapView = mapView
		self.stopLayer = stopLayer
	}

	func show(_ lines: [LineTrace]) {
		bundling?.cancel()
		guard !lines.isEmpty else {
			bundle = []
			anchor()
			return draw()
		}
		bundling = Task {
			let paths = await Self.bundle(lines)
			if Task.isCancelled { return }
			bundle = zip(lines, paths).map { .init(lineId: $0.lineId, colors: $0.colors, paths: $1) }
			anchor()
			draw()
		}
	}

	func show(_ stops: [LineStop]) {
		self.stops = stops
		anchor()
		drawStops()
	}

	private func anchor() {
		let axes = Dictionary(bundle.map { ($0.lineId, $0.paths.map { $0.vertices.map(\.point.vector) }) }) { $1 }
		var anchors: [String: [StopAnchor]] = [:]
		for stop in stops {
			guard let axis = axes[stop.lineId], let latitude = stop.platforms.first?.latitude else { continue }
			let meter = MKMapPointsPerMeterAtLatitude(latitude)
			for point in Self.points(of: stop, on: axis, meter: meter) {
				let shared = anchors[stop.ref]?.firstIndex {
					($0.point - point).length < Self.platformDistance * meter
						&& $0.point.snapped(to: axis, within: Self.sharedPathDistance * meter) != nil
				}
				guard let shared else {
					anchors[stop.ref, default: []].append(.init(point: point, stops: [stop]))
					continue
				}
				if anchors[stop.ref]?[shared].stops.contains(where: { $0.lineId == stop.lineId }) == false {
					anchors[stop.ref]?[shared].stops.append(stop)
				}
			}
		}
		self.anchors = anchors
	}

	private static func points(of stop: LineStop, on axis: [[SIMD2<Double>]], meter: Double) -> [SIMD2<Double>] {
		var groups: [[SIMD2<Double>]] = []
		for platform in stop.platforms.map({ MKMapPoint($0).vector }) {
			let point = platform.snapped(to: axis, within: stopDistance * meter) ?? platform
			if let index = groups.firstIndex(where: { ($0[0] - point).length < platformDistance * meter }) {
				groups[index].append(point)
			} else {
				groups.append([point])
			}
		}
		return groups.map { $0.reduce(.zero, +) / Double($0.count) }
	}

	private func drawStops() {
		let lines = Dictionary(bundle.enumerated().map { ($1.lineId, (order: $0, line: $1)) }) { $1 }
		let paths = lines.mapValues { $0.line.points(scale: scale).map { $0.map(\.vector) } }
		stopLayer.show(anchors.flatMap { ref, anchors in
			anchors.enumerated().compactMap { index, anchor -> PathStopMark? in
				guard let stop = anchor.stops.first, let (order, line) = lines[stop.lineId] else { return nil }
				let points = anchor.stops.map { anchor.point.snapped(to: paths[$0.lineId] ?? [], within: .infinity) ?? anchor.point }
				var ends = (points[0], points[0])
				for a in points { for b in points where (b - a).length > (ends.1 - ends.0).length { ends = (a, b) } }
				return .init(
					id: "\(ref)|\(index)", ref: ref, name: stop.name, coordinate: MKMapPoint((ends.0 + ends.1) / 2).coordinate,
					span: ends.1 - ends.0, colors: stop.colors, dotColors: .shared(by: anchor.stops.map(\.colors)), order: order,
					labelMinimumZoom: stop.labelMinimumZoom, isNarrow: line.isShifted, isSelected: stop.isSelected)
			}
		})
	}

	@concurrent private nonisolated static func bundle(_ lines: [LineTrace]) async -> [[BundledPath]] {
		LineBundle.paths(for: lines.map(\.segments))
	}

	func cameraMoved() { rescale(threshold: 0.2) }
	func cameraSettled() { rescale(threshold: 0.01) }

	private func rescale(threshold: Double) {
		guard abs(log2(mapView.mapPointsPerPoint / scale)) > threshold else { return }
		if bundle.contains(where: \.isShifted) { draw() }
	}

	private func draw() {
		scale = mapView.mapPointsPerPoint
		let previous = overlays
		overlays = LineOverlay.overlays(for: bundle, scale: scale)
		mapView.addOverlays(overlays, level: .aboveRoads)
		drawStops()
		if overlays.isEmpty { mapView.removeOverlays(previous) } else { mapView.removeOverlaysOnceReplaced(previous) }
	}
}

private struct BundledLine {
	static let width = 4.0

	let lineId: Int
	let colors: LineColors
	let paths: [BundledPath]
	let isShifted: Bool

	init(lineId: Int, colors: LineColors, paths: [BundledPath]) {
		self.lineId = lineId
		self.colors = colors
		self.paths = paths
		isShifted = paths.contains(where: \.isShifted)
	}

	func points(scale: Double) -> [[MKMapPoint]] { paths.map { $0.points(spacing: Self.width * scale, tolerance: scale / 2) } }
}

private final class LineOverlay: MKMultiPolyline, DrawnOverlay {
	private static let casingWidth = 6.0

	private var color = UIColor.ink
	private var lineWidth = 0.0

	static func overlays(for lines: [BundledLine], scale: Double) -> [LineOverlay] {
		let drawn = lines.map { line in
			let polylines = line.points(scale: scale).map { MKPolyline(points: $0, count: $0.count) }
			return (colors: line.colors, polylines: polylines)
		}
		return drawn.map { overlay($0.polylines, $0.colors.foreground, casingWidth) }
			+ drawn.map { overlay($0.polylines, $0.colors.background, BundledLine.width) }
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

import MapKit

/// Arrêt à poser sur la carte : une station, ou l'un de ses quais au zoom le plus fort.
nonisolated struct StopMark: Equatable, Sendable {
	struct Badge: Hashable, Sendable {
		let text: String
		let colors: LineColors
	}

	let ref: String
	let coordinate: CLLocationCoordinate2D
	let name: String
	let mode: VehicleType
	var badges: [Badge] = []
	let isSelected: Bool
}

final class StopLayer {
	private let mapView: MKMapView
	private let labels: LabelLayout
	private var stops: [String: StopAnnotation] = [:]

	init(mapView: MKMapView, labels: LabelLayout) {
		self.mapView = mapView
		self.labels = labels
		mapView.register(StopAnnotationView.self)
	}

	func show(_ marks: [StopMark]) {
		let wanted = Dictionary(marks.map { ($0.ref, $0) }) { $1 }
		let obsolete = stops.filter { wanted[$0.key] != $0.value.mark }
		for ref in obsolete.keys { stops[ref] = nil }
		let added = wanted.values.filter { stops[$0.ref] == nil }.map { StopAnnotation($0) }
		for annotation in added { stops[annotation.mark.ref] = annotation }
		mapView.removeAnnotations(Array(obsolete.values))
		mapView.addAnnotations(added)
		labels.schedule()
	}

	func mapAppearanceChanged() {
		for stop in stops.values { (mapView.view(for: stop) as? StopAnnotationView)?.configure(stop.mark, isDark: mapView.isDark) }
	}

	func nearest(to point: CGPoint) -> (mark: StopMark, distance: Double)? {
		stops.values
			.map { stop in
				let tip = mapView.point(for: stop.coordinate)
				let plate = StopSign.plateFromTip
				return (stop.mark, CGPoint(x: tip.x + plate.midX, y: tip.y + plate.midY).distance(to: point))
			}
			.min { $0.1 < $1.1 }
	}
}

/// Plaque sur sa hampe, dont la pointe marque l'emplacement exact de l'arrêt.
enum StopSign {
	static let size = CGSize(width: 24, height: 32)
	static let plate = CGRect(x: 2, y: 2, width: 20, height: 20)
	static let tip = CGPoint(x: 12, y: 31)
	static let plateFromTip = plate.offsetBy(dx: -tip.x, dy: -tip.y)
}

private final class StopAnnotation: NSObject, DrawnAnnotation {
	let mark: StopMark
	var coordinate: CLLocationCoordinate2D { mark.coordinate }

	init(_ mark: StopMark) { self.mark = mark }

	func makeView(in mapView: MKMapView) -> MKAnnotationView {
		let view = mapView.dequeue(StopAnnotationView.self, for: self)
		view.configure(mark, isDark: mapView.isDark)
		return view
	}
}

private final class StopAnnotationView: LabeledAnnotationView {
	private let signLayer = CALayer()

	override var obstacle: CGRect? { StopSign.plateFromTip }

	override init(annotation: (any MKAnnotation)?, reuseIdentifier: String?) {
		super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
		frame.size = StopSign.size
		centerOffset = .init(x: bounds.midX - StopSign.tip.x, y: bounds.midY - StopSign.tip.y)
		signLayer.anchorPoint = .init(x: 0.5, y: 1)
		signLayer.frame = bounds
		addLayerBelowLabel(signLayer)
	}

	func configure(_ mark: StopMark, isDark: Bool) {
		let scale = mark.isSelected ? 1.3 : 1
		signLayer.contents = MarkerImage.stop(mark.mode, isSelected: mark.isSelected).image.cgImage
		signLayer.transform = CATransform3DMakeScale(scale, scale, 1)
		zPriority = .init(mark.isSelected ? 590 : 200)
		labelPriority = mark.isSelected ? 1900 : 100
		labelMinimumZoom = mark.isSelected ? 0 : 15

		// Le nom à droite de la plaque, centré sur elle ; les indices de ligne pendent dessous.
		let label = MarkerImage.stopName(mark.name, badges: mark.badges, isDark: isDark).image
		let nameHeight = label.size.height - label.alignmentRectInsets.bottom
		let plate = StopSign.plate
		setLabel(label, at: .init(
			x: plate.midX + (plate.width / 2 + 1) * scale + 1,
			y: bounds.maxY - (bounds.maxY - plate.midY) * scale - nameHeight / 2))
	}
}

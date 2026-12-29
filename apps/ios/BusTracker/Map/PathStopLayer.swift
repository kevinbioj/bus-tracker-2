import MapKit

nonisolated struct PathStopMark: Equatable, Sendable {
	let id: String
	let ref: String
	let name: String
	var coordinate: CLLocationCoordinate2D
	/// D'un bord à l'autre du faisceau de lignes, en points de la carte.
	var span = SIMD2<Double>.zero
	let colors: LineColors
	var dotColors: LineColors?
	var kind = CallKind.regular
	var order = 0
	let labelMinimumZoom: Double
	var isNarrow = false
	let isSelected: Bool
}

final class PathStopLayer {
	enum Style {
		case journey
		case lines
	}

	fileprivate struct Context {
		let style: Style
		let zoom: Double
		let heading: Double

		func length(of span: SIMD2<Double>) -> Double { span.length / Viewport.mapPointsPerPoint(atZoom: zoom) }
	}

	private let mapView: MKMapView
	private let labels: LabelLayout
	private let style: Style
	private let dots: AnnotationSet<PathStopAnnotation>
	/// À part des points : dans une desserte, les véhicules passent entre les deux.
	private let names: AnnotationSet<PathStopAnnotation>
	private var annotations: [PathStopAnnotation] { Array(dots.all) + names.all }
	private var drawn: Context?
	private var context: Context { .init(style: style, zoom: mapView.zoom, heading: mapView.camera.heading) }

	init(mapView: MKMapView, labels: LabelLayout, style: Style) {
		self.mapView = mapView
		self.labels = labels
		self.style = style
		dots = .init(mapView: mapView)
		names = .init(mapView: mapView)
		mapView.register(PathStopView.self)
		mapView.register(PathStopNameView.self)
	}

	func show(_ marks: [PathStopMark]) {
		let wanted = Dictionary(marks.map { ($0.id, $0) }) { $1 }
		dots.show(wanted) { PathStopAnnotation($0, self) }
		names.show(wanted) { PathStopNameAnnotation($0, self) }
		let context = context
		for annotation in annotations {
			guard let mark = wanted[annotation.mark.id], annotation.mark != mark else { continue }
			if annotation.coordinate != mark.coordinate { annotation.coordinate = mark.coordinate }
			annotation.mark = mark
			view(for: annotation)?.configure(mark, context)
		}
		labels.schedule()
	}

	func cameraMoved() {
		let context = context
		if let drawn, abs(context.zoom - drawn.zoom) < 0.05, abs(context.heading - drawn.heading) < 0.5 { return }
		drawn = context
		for annotation in dots.all { (view(for: annotation) as? PathStopView)?.resize(annotation.mark, context) }
	}

	func nearest(to point: CGPoint) -> (mark: PathStopMark, distance: Double)? {
		dots.all
			.map { ($0.mark, mapView.point(for: $0.coordinate).distance(to: point)) }
			.min { $0.1 < $1.1 }
	}

	private func view(for annotation: PathStopAnnotation) -> (any PathStopDrawnView)? {
		mapView.view(for: annotation) as? any PathStopDrawnView
	}

	fileprivate func makeView<View: PathStopDrawnView>(_ type: View.Type, for annotation: PathStopAnnotation) -> View {
		let view = mapView.dequeue(type, for: annotation)
		view.configure(annotation.mark, context)
		return view
	}
}

private protocol PathStopDrawnView: LabeledAnnotationView {
	func configure(_ mark: PathStopMark, _ context: PathStopLayer.Context)
}

private class PathStopAnnotation: NSObject, DrawnAnnotation {
	fileprivate var mark: PathStopMark
	@objc dynamic var coordinate: CLLocationCoordinate2D
	fileprivate unowned let layer: PathStopLayer

	init(_ mark: PathStopMark, _ layer: PathStopLayer) {
		self.mark = mark
		self.layer = layer
		coordinate = mark.coordinate
	}

	func makeView(in _: MKMapView) -> MKAnnotationView { layer.makeView(PathStopView.self, for: self) }
}

private final class PathStopNameAnnotation: PathStopAnnotation {
	override func makeView(in _: MKMapView) -> MKAnnotationView { layer.makeView(PathStopNameView.self, for: self) }
}

private final class PathStopNameView: LabeledAnnotationView, PathStopDrawnView {
	override init(annotation: (any MKAnnotation)?, reuseIdentifier: String?) {
		super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
		frame.size = PathStopView.size
	}

	func configure(_ mark: PathStopMark, _ context: PathStopLayer.Context) {
		labelMinimumZoom = mark.labelMinimumZoom
		let x = (mark.isSelected ? 20 : 17) + context.length(of: mark.span) / 2
		rank =
			switch context.style {
			case _ where mark.isSelected: .selectedStopName(order: mark.order)
			case .journey: .callName(order: mark.order)
			case .lines: .lineStopName(order: mark.order)
			}
		setLabel(TagDrawing(text: mark.name, colors: mark.colors, isMuted: mark.kind == .skipped).image, at: .init(x: x, y: -1))
	}
}

private final class PathStopView: LabeledAnnotationView, PathStopDrawnView {
	static let size = CGSize(width: 14, height: 14)

	private let dotLayer = CALayer()

	override init(annotation: (any MKAnnotation)?, reuseIdentifier: String?) {
		super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
		frame.size = Self.size
		dotLayer.frame = bounds
		// Seule la colonne du milieu s'étire : le disque devient une pilule.
		dotLayer.contentsCenter = .init(x: 0.48, y: 0, width: 0.04, height: 1)
		addLayerBelowLabel(dotLayer)
	}

	func configure(_ mark: PathStopMark, _ context: PathStopLayer.Context) {
		rank = mark.isSelected ? .selectedStop : .call
		dotLayer.contents = PathStopDrawing(colors: mark.dotColors ?? mark.colors, kind: mark.kind).image.cgImage
		resize(mark, context)
	}

	fileprivate func resize(_ mark: PathStopMark, _ context: PathStopLayer.Context) {
		let share = ((context.zoom - 10) / 4).clamped(to: 0...1)
		let length = context.length(of: mark.span)
		var scale = mark.isSelected ? 1.5 : (0.5 + 0.5 * share) * (mark.isNarrow ? 0.7 : 1)
		if length > 0 { scale = max(scale, 0.65) }
		dotLayer.bounds.size = .init(width: Self.size.width + length / scale, height: Self.size.height)
		let angle = atan2(mark.span.y, mark.span.x) - context.heading * .pi / 180
		dotLayer.transform = CATransform3DScale(CATransform3DMakeRotation(length > 0 ? angle : 0, 0, 0, 1), scale, scale, 1)
	}
}

private struct PathStopDrawing: MarkerDrawing {
	let colors: LineColors
	let kind: CallKind

	func draw() -> UIImage {
		MarkerImage.render(PathStopView.size) { context in
			func disc(_ outline: UIColor, _ inside: UIColor) {
				context.setFillColor(outline.cgColor)
				context.fillEllipse(in: .init(x: 1.5, y: 1.5, width: 11, height: 11))
				context.setFillColor(inside.cgColor)
				context.fillEllipse(in: .init(x: 3, y: 3, width: 8, height: 8))
			}
			switch kind {
			case .regular: disc(colors.background, colors.foreground)
			case .extra: disc(.white, UIColor(hex: "CA8A04")!)
			case .skipped:
				for (color, width) in [(UIColor.white, 4.5), (UIColor(hex: Palette.brightRed)!, 2.25)] {
					context.setStrokeColor(color.cgColor)
					context.setLineWidth(width)
					context.setLineCap(.round)
					context.move(to: .init(x: 3.5, y: 3.5))
					context.addLine(to: .init(x: 10.5, y: 10.5))
					context.move(to: .init(x: 10.5, y: 3.5))
					context.addLine(to: .init(x: 3.5, y: 10.5))
					context.strokePath()
				}
			}
		}
	}
}

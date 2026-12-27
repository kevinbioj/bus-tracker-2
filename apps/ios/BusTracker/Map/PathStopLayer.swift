import MapKit

/// Arrêt posé sur un tracé : point de la couleur de texte de la ligne, cerclé de sa couleur de fond.
nonisolated struct PathStopMark: Equatable, Sendable {
	let id: String
	/// À ouvrir au toucher : la station d'une ligne, le quai d'une course.
	let ref: String
	let name: String
	var coordinate: CLLocationCoordinate2D
	/// D'un bord à l'autre du faisceau de lignes que l'arrêt dessert, en points de la carte : le point s'étire en pilule.
	var span = SIMD2<Double>.zero
	/// Celles du nom, et du point à défaut de `dotColors`.
	let colors: LineColors
	var dotColors: LineColors?
	var kind = CallKind.regular
	/// Rang dans la desserte, ou de la ligne parmi celles filtrées : à l'étroit, les premiers gardent leur nom.
	var order = 0
	let labelMinimumZoom: Double
	/// À l'étroit entre les lignes d'un tronc commun.
	var isNarrow = false
	let isSelected: Bool
}

final class PathStopLayer {
	enum Style {
		/// Desserte d'une course : ses noms passent avant tout le reste.
		case journey
		/// Lignes filtrées : les noms de leurs arrêts cèdent la place aux véhicules.
		case lines
	}

	fileprivate struct Context {
		let style: Style
		let zoom: Double
		/// Cap de la carte, en degrés.
		let heading: Double

		/// Longueur à l'écran.
		func length(of span: SIMD2<Double>) -> Double { span.length / Viewport.mapPointsPerPoint(atZoom: zoom) }
	}

	private let mapView: MKMapView
	private let labels: LabelLayout
	private let style: Style
	private var stops: [String: [PathStopAnnotation]] = [:]
	private var drawn: Context?
	private var context: Context { .init(style: style, zoom: mapView.zoom, heading: mapView.camera.heading) }

	init(mapView: MKMapView, labels: LabelLayout, style: Style) {
		self.mapView = mapView
		self.labels = labels
		self.style = style
		mapView.register(PathStopView.self)
		mapView.register(PathStopNameView.self)
	}

	func show(_ marks: [PathStopMark]) {
		let wanted = Dictionary(marks.map { ($0.id, $0) }) { $1 }
		let obsolete = stops.filter { wanted[$0.key] == nil }
		for id in obsolete.keys { stops[id] = nil }
		mapView.removeAnnotations(obsolete.values.flatMap(\.self))

		let context = context
		var added: [PathStopAnnotation] = []
		for mark in wanted.values {
			guard let annotations = stops[mark.id] else {
				let annotations = [PathStopAnnotation(mark, self), PathStopNameAnnotation(mark, self)]
				stops[mark.id] = annotations
				added += annotations
				continue
			}
			for annotation in annotations where annotation.mark != mark {
				if annotation.coordinate != mark.coordinate { annotation.coordinate = mark.coordinate }
				annotation.mark = mark
				view(for: annotation)?.configure(mark, context)
			}
		}
		mapView.addAnnotations(added)
		labels.schedule()
	}

	func cameraMoved() {
		let context = context
		if let drawn, abs(context.zoom - drawn.zoom) < 0.05, abs(context.heading - drawn.heading) < 0.5 { return }
		drawn = context
		for annotation in stops.values.joined() { (view(for: annotation) as? PathStopView)?.resize(annotation.mark, context) }
	}

	func nearest(to point: CGPoint) -> (mark: PathStopMark, distance: Double)? {
		stops.values.compactMap(\.first)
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

/// À part du point : dans une desserte, les véhicules passent entre les deux.
private final class PathStopNameAnnotation: PathStopAnnotation {
	override func makeView(in _: MKMapView) -> MKAnnotationView { layer.makeView(PathStopNameView.self, for: self) }
}

private final class PathStopNameView: LabeledAnnotationView, PathStopDrawnView {
	override init(annotation: (any MKAnnotation)?, reuseIdentifier: String?) {
		super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
		frame.size = PathStopView.size
	}

	func configure(_ mark: PathStopMark, _ context: PathStopLayer.Context) {
		labelMinimumZoom = mark.isSelected ? 0 : mark.labelMinimumZoom
		let x = (mark.isSelected ? 20 : 17) + context.length(of: mark.span) / 2
		rank =
			switch context.style {
			case .journey: .callName(order: mark.isSelected ? -1 : mark.order)
			case .lines: mark.isSelected ? .callName(order: mark.order - MapFilter.maximumLines) : .lineStopName(order: mark.order)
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

	/// Vus de loin, les arrêts d'une ligne se toucheraient à leur taille normale.
	fileprivate func resize(_ mark: PathStopMark, _ context: PathStopLayer.Context) {
		let share = ((context.zoom - 10) / 4).clamped(to: 0...1)
		let length = context.length(of: mark.span)
		var scale = mark.isSelected ? 1.5 : (0.5 + 0.5 * share) * (mark.isNarrow ? 0.7 : 1)
		// Une pilule couvre toute la largeur du faisceau, liserés compris.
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

import MapKit

nonisolated struct CallMark: Equatable, Sendable {
	let order: Int
	let name: String
	let coordinate: CLLocationCoordinate2D
	let colors: LineColors
	let kind: Journey.CallKind
}

final class CallLayer {
	private let mapView: MKMapView
	private let labels: LabelLayout
	private var calls: [CallAnnotation] = []

	init(mapView: MKMapView, labels: LabelLayout) {
		self.mapView = mapView
		self.labels = labels
		mapView.register(CallAnnotationView.self)
	}

	func show(_ marks: [CallMark]) {
		mapView.removeAnnotations(calls)
		calls = marks.map { CallAnnotation($0) }
		mapView.addAnnotations(calls)
		labels.schedule()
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

private final class CallAnnotationView: LabeledAnnotationView {
	static let size = CGSize(width: 14, height: 14)

	private let dotLayer = CALayer()

	override init(annotation: (any MKAnnotation)?, reuseIdentifier: String?) {
		super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
		frame.size = Self.size
		dotLayer.frame = bounds
		addLayerBelowLabel(dotLayer)
		labelMinimumZoom = 11
	}

	func configure(_ mark: CallMark) {
		dotLayer.contents = CallDrawing(colors: mark.colors, kind: mark.kind).image.cgImage
		rank = .call(order: mark.order)
		setLabel(TagDrawing(text: mark.name, colors: mark.colors, opacity: mark.kind == .skipped ? 0.4 : 0.8).image, at: .init(x: 17, y: -1))
	}
}

private struct CallDrawing: MarkerDrawing {
	let colors: LineColors
	let kind: Journey.CallKind

	func draw() -> UIImage {
		MarkerImage.render(CallAnnotationView.size) { context in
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

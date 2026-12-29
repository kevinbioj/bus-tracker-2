import MapKit

extension MKMapView {
	func register(_ type: LabeledAnnotationView.Type) {
		register(type, forAnnotationViewWithReuseIdentifier: String(describing: type))
	}

	func dequeue<View: LabeledAnnotationView>(_ type: View.Type, for annotation: any MKAnnotation) -> View {
		dequeueReusableAnnotationView(withIdentifier: String(describing: type), for: annotation) as! View
	}
}

enum MarkerRank {
	case selectedVehicle, vehicle(Float), selectedStop, selectedStopName(order: Int), call, callName(order: Int), lineStopName(order: Int), stop

	fileprivate var isSelected: Bool {
		switch self {
		case .selectedVehicle, .selectedStop, .selectedStopName: true
		case .vehicle, .call, .callName, .lineStopName, .stop: false
		}
	}

	fileprivate var zPriority: MKAnnotationViewZPriority {
		switch self {
		case .selectedStopName, .callName: .max
		case .selectedVehicle: .init(900)
		case .vehicle(let rank): .init(600 + rank)
		case .selectedStop: .init(590)
		case .lineStopName: .init(510)
		case .call: .init(500)
		case .stop: .init(200)
		}
	}

	fileprivate var labelPriority: Float {
		switch self {
		case .selectedVehicle: 2000
		case .selectedStop: 1900
		case .selectedStopName(let order): 1800 - Float(min(order, 250))
		case .callName(let order): 1500 - Float(order)
		case .vehicle(let rank): 1000 + rank
		case .lineStopName(let order): 100 - Float(order)
		case .call, .stop: 100
		}
	}
}

class LabeledAnnotationView: MKAnnotationView {
	fileprivate let labelLayer = CALayer()
	/// Position du libellé, relative au point de l'annotation à l'écran.
	fileprivate var labelFrame: CGRect?
	var rank = MarkerRank.stop { didSet { zPriority = rank.zPriority } }
	var labelMinimumZoom = 0.0
	/// Partie du marqueur, relative à son point, que le libellé d'un marqueur semblable ne doit pas recouvrir.
	var obstacle: CGRect? { nil }

	override init(annotation: (any MKAnnotation)?, reuseIdentifier: String?) {
		super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
		isUserInteractionEnabled = false
		isEnabled = false
		collisionMode = .none
		displayPriority = .required
		Self.prepare(labelLayer, animatesOpacity: true)
		layer.addSublayer(labelLayer)
		labelLayer.opacity = 0
	}

	@available(*, unavailable)
	required init?(coder _: NSCoder) { fatalError() }

	override func prepareForReuse() {
		super.prepareForReuse()
		labelLayer.opacity = 0
	}

	func addLayerBelowLabel(_ sublayer: CALayer) {
		Self.prepare(sublayer, animatesOpacity: false)
		layer.insertSublayer(sublayer, below: labelLayer)
	}

	/// Sans quoi Core Animation fondrait chaque changement d'image. Seul le libellé apparaît en fondu.
	private static func prepare(_ sublayer: CALayer, animatesOpacity: Bool) {
		let still = ["contents", "bounds", "position", "transform"] + (animatesOpacity ? [] : ["opacity"])
		sublayer.actions = Dictionary(uniqueKeysWithValues: still.map { ($0, NSNull()) })
		sublayer.contentsScale = MarkerImage.scale
	}

	/// `origin` s'exprime dans la vue du marqueur.
	func setLabel(_ image: UIImage?, at origin: CGPoint = .zero) {
		labelLayer.contents = image?.cgImage
		guard let image else {
			labelFrame = nil
			return
		}
		labelLayer.frame = .init(origin: origin, size: image.size)
		let anchor = CGPoint(x: bounds.midX - centerOffset.x, y: bounds.midY - centerOffset.y)
		labelFrame = labelLayer.frame.offsetBy(dx: -anchor.x, dy: -anchor.y)
	}

	fileprivate func setLabelVisible(_ isVisible: Bool) {
		let opacity: Float = isVisible ? 1 : 0
		if labelLayer.opacity != opacity { labelLayer.opacity = opacity }
	}
}

final class LabelLayout {
	private let mapView: MKMapView
	private var lastLayout = Date.distantPast
	private var pending: Task<Void, Never>?

	init(mapView: MKMapView) { self.mapView = mapView }

	func schedule() {
		guard pending == nil else { return }
		pending = Task { [weak self] in
			try? await Task.sleep(for: .milliseconds(120))
			self?.pending = nil
			self?.layout()
		}
	}

	func layoutWhileMoving() {
		guard lastLayout.timeIntervalSinceNow < -0.15 else { return }
		lastLayout = .now
		layout()
	}

	func layout() {
		let zoom = mapView.zoom
		let screen = mapView.bounds.insetBy(dx: -80, dy: -40)
		var candidates: [(view: LabeledAnnotationView, frame: CGRect)] = []
		var obstacles: [(view: LabeledAnnotationView, frame: CGRect)] = []
		for annotation in mapView.annotations {
			guard let view = mapView.view(for: annotation) as? LabeledAnnotationView else { continue }
			let anchor = mapView.point(for: annotation.coordinate)
			let isEligible = view.rank.isSelected || zoom >= view.labelMinimumZoom
			if isEligible, let obstacle = view.obstacle { obstacles.append((view, obstacle.offsetBy(dx: anchor.x, dy: anchor.y))) }
			if isEligible, let frame = view.labelFrame?.offsetBy(dx: anchor.x, dy: anchor.y), screen.intersects(frame) {
				candidates.append((view, frame))
			} else {
				view.setLabelVisible(false)
			}
		}

		candidates.sort { $0.view.rank.labelPriority > $1.view.rank.labelPriority }
		var placed: [CGRect] = []
		for (view, frame) in candidates {
			let hidesNeighbor = view.obstacle != nil && obstacles.contains { $0.view !== view && $0.frame.intersects(frame) }
			let isVisible = !hidesNeighbor && !placed.contains { $0.intersects(frame) }
			if isVisible { placed.append(frame) }
			view.setLabelVisible(isVisible)
		}
	}
}

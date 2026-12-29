import MapKit

final class AnnotationSet<Annotation: MKAnnotation> {
	private let mapView: MKMapView
	private var annotations: [String: Annotation] = [:]

	init(mapView: MKMapView) { self.mapView = mapView }

	var all: some Collection<Annotation> { annotations.values }

	subscript(id: String) -> Annotation? { annotations[id] }

	func show<Item>(
		_ items: [String: Item], replacing isObsolete: (Annotation, Item) -> Bool = { _, _ in false }, make: (Item) -> Annotation
	) {
		let removed = annotations.filter { id, annotation in items[id].map { isObsolete(annotation, $0) } ?? true }
		for id in removed.keys { annotations[id] = nil }
		let added = items.filter { annotations[$0.key] == nil }.mapValues(make)
		annotations.merge(added) { $1 }
		mapView.removeAnnotations(Array(removed.values))
		mapView.addAnnotations(Array(added.values))
	}
}

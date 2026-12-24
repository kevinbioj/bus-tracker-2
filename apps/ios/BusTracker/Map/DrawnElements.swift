import MapKit

protocol DrawnAnnotation: MKAnnotation {
	func makeView(in mapView: MKMapView) -> MKAnnotationView
}

nonisolated protocol DrawnOverlay: MKOverlay {
	@MainActor func makeRenderer() -> MKOverlayRenderer
}

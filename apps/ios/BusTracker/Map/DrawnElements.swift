import MapKit

protocol DrawnAnnotation: MKAnnotation {
	func makeView(in mapView: MKMapView) -> MKAnnotationView
}

nonisolated protocol DrawnOverlay: MKOverlay {
	@MainActor func makeRenderer() -> MKOverlayRenderer
}

extension MKMapView {
	/// Le temps que les nouveaux tracés s'affichent : retirés aussitôt, les anciens laisseraient la carte clignoter.
	func removeOverlaysOnceReplaced(_ overlays: [any MKOverlay]) {
		Task {
			try? await Task.sleep(for: .milliseconds(150))
			removeOverlays(overlays)
		}
	}
}

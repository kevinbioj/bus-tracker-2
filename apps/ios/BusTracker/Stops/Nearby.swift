import MapKit

struct NearbyOrigin {
	var coordinate: CLLocationCoordinate2D
	var followsMap: Bool
}

extension AppModel {
	func searchNearby() async {
		if await location.authorize(), let coordinate = location.coordinate {
			sheet.nearbyOrigin = .init(coordinate: coordinate, followsMap: false)
			map.center(on: .place(at: coordinate))
		} else {
			sheet.nearbyOrigin = .init(coordinate: map.visibleCenter, followsMap: true)
		}
	}

	func attachNearbyToMap() {
		if sheet.top == .nearby { sheet.nearbyOrigin?.followsMap = true }
	}

	func moveNearbyToMapCenter() {
		guard sheet.isNearbyAroundMap, let origin = sheet.nearbyOrigin?.coordinate else { return }
		let center = map.visibleCenter
		if MKMapPoint(origin).distance(to: MKMapPoint(center)) > 50 { sheet.nearbyOrigin?.coordinate = center }
	}

	func recenterNearby() {
		guard !map.isMovedByUser, sheet.isNearbyAroundMap, let origin = sheet.nearbyOrigin?.coordinate else { return }
		map.center(on: .init(center: origin, zoom: map.zoom))
	}
}

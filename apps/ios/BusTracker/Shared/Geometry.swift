import MapKit

nonisolated extension CLLocationCoordinate2D: @retroactive Equatable {
	public static func == (a: Self, b: Self) -> Bool { a.latitude == b.latitude && a.longitude == b.longitude }
}

/// Endroit de la carte. Le zoom suit l'échelle de MapLibre, comme sur le site : un monde de 512 points au zoom 0.
nonisolated struct Viewport: Equatable, Sendable {
	var center: CLLocationCoordinate2D
	var zoom: Double

	static let france = Viewport(center: .init(latitude: 47.01826, longitude: 3.00332), zoom: 4.6)

	static func place(at coordinate: CLLocationCoordinate2D) -> Viewport { .init(center: coordinate, zoom: 15.5) }

	static func mapPointsPerPoint(atZoom zoom: Double) -> Double { MKMapSize.world.width / (512 * pow(2, zoom)) }
	static func zoom(mapPointsPerPoint: Double) -> Double { log2(MKMapSize.world.width / (512 * mapPointsPerPoint)) }
}

nonisolated extension Viewport {
	/// Ordre des adresses du site et de l'API.
	init?(longitudeLatitudeZoom values: [Double]) {
		guard values.count == 3 else { return nil }
		self.init(center: .init(latitude: values[1], longitude: values[0]), zoom: values[2])
	}
}

extension Viewport: Storable {
	init?(stored: Any) {
		guard let values = stored as? [Double], values.count == 3 else { return nil }
		self.init(center: .init(latitude: values[0], longitude: values[1]), zoom: values[2])
	}

	var stored: Any { [center.latitude, center.longitude, zoom] }
}

nonisolated struct Bounds: Equatable, Sendable {
	var south: Double
	var west: Double
	var north: Double
	var east: Double

	static let world = Bounds(south: -90, west: -180, north: 90, east: 180)

	func widened(by ratio: Double, meters: Double = 0) -> Bounds {
		let latitudeMargin = (north - south) * ratio + meters / 111_320
		let longitudeMargin = (east - west) * ratio + meters / (111_320 * max(0.01, cos((north + south) / 2 * .pi / 180)))
		return .init(
			south: max(-90, south - latitudeMargin), west: max(-180, west - longitudeMargin),
			north: min(90, north + latitudeMargin), east: min(180, east + longitudeMargin))
	}

	/// Noms des quatre côtés dans l'API REST comme dans le protocole temps réel.
	var sides: [String: Double] { ["swLat": south, "swLon": west, "neLat": north, "neLon": east] }
}

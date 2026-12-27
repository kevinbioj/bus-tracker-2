import MapKit

nonisolated extension CLLocationCoordinate2D: @retroactive Equatable {
	public static func == (a: Self, b: Self) -> Bool { a.latitude == b.latitude && a.longitude == b.longitude }
}

nonisolated protocol Located {
	var latitude: Double { get }
	var longitude: Double { get }
}

nonisolated extension Located {
	var coordinate: CLLocationCoordinate2D { .init(latitude: latitude, longitude: longitude) }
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
	var sides: [String: Double] {
		[
			CodingKeys.south.rawValue: south, CodingKeys.west.rawValue: west,
			CodingKeys.north.rawValue: north, CodingKeys.east.rawValue: east,
		]
	}

	var corners: [CLLocationCoordinate2D] {
		[.init(latitude: south, longitude: west), .init(latitude: north, longitude: east)]
	}
}

nonisolated extension Bounds: Decodable {
	fileprivate enum CodingKeys: String, CodingKey {
		case south = "swLat", west = "swLon", north = "neLat", east = "neLon"
	}
}

nonisolated extension Comparable {
	func clamped(to range: ClosedRange<Self>) -> Self { min(max(self, range.lowerBound), range.upperBound) }
}

nonisolated extension MKMapPoint {
	init(_ vector: SIMD2<Double>) { self.init(x: vector.x, y: vector.y) }

	var vector: SIMD2<Double> { .init(x, y) }
}

nonisolated extension SIMD2<Double> {
	/// Point le plus proche sur l'un des tracés, ou rien s'ils passent tous plus loin que `reach`.
	func snapped(to paths: [[Self]], within reach: Double) -> Self? {
		var best: (point: Self, distance: Double)?
		for path in paths {
			for (a, b) in zip(path, path.dropFirst()) {
				let point = a + (b - a) * ratio(alongSegment: a, b)
				let distance = (self - point).length
				if distance <= best?.distance ?? reach { best = (point, distance) }
			}
		}
		return best?.point
	}
}

nonisolated extension SIMD where Scalar == Double {
	var length: Double { dot(self).squareRoot() }

	func dot(_ other: Self) -> Double { (self * other).sum() }

	/// Part du segment, de 0 à 1, où se trouve son point le plus proche.
	func ratio(alongSegment a: Self, _ b: Self) -> Double {
		let vector = b - a
		let squared = vector.dot(vector)
		return squared == 0 ? 0 : Swift.min(1, Swift.max(0, (self - a).dot(vector) / squared))
	}

	func distance(toSegment a: Self, _ b: Self) -> Double { (self - a - (b - a) * ratio(alongSegment: a, b)).length }
}

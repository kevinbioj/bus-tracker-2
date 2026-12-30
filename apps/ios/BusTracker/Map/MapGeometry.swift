import MapKit

extension MKMapView {
	private var shownWidth: SIMD2<Double> {
		let left = MKMapPoint(convert(.init(x: 0, y: bounds.height / 2), toCoordinateFrom: self))
		let right = MKMapPoint(convert(.init(x: bounds.width, y: bounds.height / 2), toCoordinateFrom: self))
		return .init(right.x - left.x, right.y - left.y)
	}

	var mapPointsPerPoint: Double {
		guard bounds.width > 0 else { return 1 }
		return max(shownWidth.length / bounds.width, 0.001)
	}

	var shownHeading: Double {
		guard bounds.width > 0 else { return 0 }
		let width = shownWidth
		return atan2(width.y, width.x) * 180 / .pi
	}

	var zoom: Double { Viewport.zoom(mapPointsPerPoint: mapPointsPerPoint) }

	var visibleBounds: Bounds {
		.init(
			south: region.center.latitude - region.span.latitudeDelta / 2,
			west: region.center.longitude - region.span.longitudeDelta / 2,
			north: region.center.latitude + region.span.latitudeDelta / 2,
			east: region.center.longitude + region.span.longitudeDelta / 2)
	}

	var isDark: Bool { traitCollection.userInterfaceStyle == .dark || preferredConfiguration is MKHybridMapConfiguration }

	func point(for coordinate: CLLocationCoordinate2D) -> CGPoint { convert(coordinate, toPointTo: self) }
}

extension CGSize {
	func middle(within insets: UIEdgeInsets) -> CGPoint {
		.init(x: (insets.left + width - insets.right) / 2, y: (insets.top + height - insets.bottom) / 2)
	}
}

extension CGPoint {
	func distance(to other: CGPoint) -> Double { hypot(other.x - x, other.y - y) }
}

nonisolated extension MKMapPoint {
	/// Distance plane, en points de la carte.
	func span(to other: MKMapPoint) -> Double { hypot(other.x - x, other.y - y) }
}

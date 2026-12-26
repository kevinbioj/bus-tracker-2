import MapKit

nonisolated struct JourneyPath: Equatable, Sendable {
	let ref: String
	let coordinates: [CLLocationCoordinate2D]
	let cancelled: [[CLLocationCoordinate2D]]
	private let distances: [Double?]
	let points: [SIMD2<Double>]
	/// Longueur cumulée, dans l'unité de la carte : celle que mesure `strokeStart`.
	let lengths: [Double]

	init(ref: String, encoded: EncodedJourneyPaths) {
		self.ref = ref
		coordinates = encoded.path.coordinates
		cancelled = encoded.cancelled?.coordinates ?? []
		distances = encoded.path.distances(count: coordinates.count)
		points = coordinates.map { MKMapPoint($0).vector }
		var lengths: [Double] = []
		for (index, point) in points.enumerated() {
			let previous = index > 0 ? points[index - 1] : point
			lengths.append((lengths.last ?? 0) + (point - previous).length)
		}
		self.lengths = lengths
	}

	/// Une même référence désigne toujours le même tracé.
	static func == (a: Self, b: Self) -> Bool { a.ref == b.ref }

	/// Part du tracé déjà parcourue, de 0 à 1. La distance parcourue prime quand elle est connue : elle ne
	/// confond pas les passages d'un tracé qui repasse au même endroit.
	func progress(of position: Journey.Position) -> Double {
		progress(at: position.coordinate, traveled: position.distanceTraveled)
	}

	/// En mètres, depuis le début du tracé.
	fileprivate func distance(to call: Call) -> Double? {
		guard let coordinate = call.coordinate, let total = lengths.last else { return nil }
		return progress(at: coordinate, traveled: call.distanceTraveled) * total * MKMetersPerMapPointAtLatitude(coordinate.latitude)
	}

	/// Longueur du tracé jusqu'à un point du segment qui mène à `index`.
	func length(onSegmentTo index: Int, ratio: Double) -> Double {
		lengths[index - 1] + ratio * (lengths[index] - lengths[index - 1])
	}

	private func progress(at coordinate: CLLocationCoordinate2D, traveled: Double?) -> Double {
		guard let total = lengths.last, total > 0 else { return 0 }
		if let traveled, distances.contains(where: { $0 != nil }) {
			for index in 1..<coordinates.count {
				guard let from = distances[index - 1], let to = distances[index] else { continue }
				if to < traveled { continue }
				let ratio = to == from ? 0 : min(1, max(0, (traveled - from) / (to - from)))
				return length(onSegmentTo: index, ratio: ratio) / total
			}
			return 1
		}

		let point = MKMapPoint(coordinate).vector
		var best = (distance: Double.infinity, length: 0.0)
		for index in points.indices.dropFirst() {
			let (a, b) = (points[index - 1], points[index])
			let distance = point.distance(toSegment: a, b)
			if distance < best.distance {
				best = (distance, length(onSegmentTo: index, ratio: point.ratio(alongSegment: a, b)))
			}
		}
		return best.length / total
	}
}

nonisolated extension Journey {
	func hasLeftOrigin(along path: JourneyPath?) -> Bool {
		calls.first.map { $0.isBeyondOrigin(at: path?.distance(to: $0)) } ?? false
	}
}

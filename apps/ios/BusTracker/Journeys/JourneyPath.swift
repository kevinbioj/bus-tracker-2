import MapKit

nonisolated struct JourneyPath: Equatable, Sendable {
	let ref: String
	let coordinates: [CLLocationCoordinate2D]
	let cancelled: [[CLLocationCoordinate2D]]
	private let distances: [Double?]
	private let mapPoints: [MKMapPoint]
	/// Longueur cumulée, dans l'unité de la carte : celle que mesure `strokeStart`.
	private let lengths: [Double]

	init(ref: String, encoded: EncodedJourneyPaths) {
		self.ref = ref
		coordinates = encoded.path.coordinates
		cancelled = encoded.cancelled?.coordinates ?? []
		distances = encoded.path.distances(count: coordinates.count)
		mapPoints = coordinates.map(MKMapPoint.init)
		var lengths: [Double] = []
		for (index, point) in mapPoints.enumerated() {
			let previous = index > 0 ? mapPoints[index - 1] : point
			lengths.append((lengths.last ?? 0) + hypot(point.x - previous.x, point.y - previous.y))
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

	fileprivate func isBeyondOrigin(_ call: Call) -> Bool? {
		guard let coordinate = call.coordinate, let total = lengths.last else { return nil }
		let progress = progress(at: coordinate, traveled: call.distanceTraveled)
		return progress * total * MKMetersPerMapPointAtLatitude(coordinate.latitude) > 60
	}

	private func progress(at coordinate: CLLocationCoordinate2D, traveled: Double?) -> Double {
		guard let total = lengths.last, total > 0 else { return 0 }
		if let traveled, distances.contains(where: { $0 != nil }) {
			for index in 1..<coordinates.count {
				guard let from = distances[index - 1], let to = distances[index] else { continue }
				if to < traveled { continue }
				let ratio = to == from ? 0 : min(1, max(0, (traveled - from) / (to - from)))
				return (lengths[index - 1] + ratio * (lengths[index] - lengths[index - 1])) / total
			}
			return 1
		}

		let point = MKMapPoint(coordinate)
		var best = (distance: Double.infinity, length: 0.0)
		for index in mapPoints.indices.dropFirst() {
			let (a, b) = (mapPoints[index - 1], mapPoints[index])
			let (dx, dy) = (b.x - a.x, b.y - a.y)
			let squared = dx * dx + dy * dy
			let ratio = squared == 0 ? 0 : min(1, max(0, ((point.x - a.x) * dx + (point.y - a.y) * dy) / squared))
			let distance = hypot(point.x - a.x - ratio * dx, point.y - a.y - ratio * dy)
			if distance < best.distance { best = (distance, lengths[index - 1] + ratio * squared.squareRoot()) }
		}
		return best.length / total
	}
}

nonisolated extension Journey {
	/// Vrai si le prochain arrêt se trouve plus loin que le départ du tracé : pour le desservir, il a fallu
	/// quitter le terminus. Son rang ne suffit pas, il commence à 0 ou à 1 selon les sources.
	func hasLeftOrigin(along path: JourneyPath?) -> Bool {
		guard let next = calls.first, next.stopOrder > 0 else { return false }
		return path?.isBeyondOrigin(next) ?? (next.stopOrder > 1)
	}
}

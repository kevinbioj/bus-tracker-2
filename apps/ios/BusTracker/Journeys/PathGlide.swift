import MapKit

/// Déplacement d'un véhicule d'un point à un autre le long de son tracé.
nonisolated struct PathGlide {
	fileprivate struct End {
		/// Longueur du tracé jusqu'à ce point.
		let length: Double
		/// Écart entre le point et le tracé.
		let offset: SIMD2<Double>
	}

	fileprivate let path: JourneyPath
	fileprivate let start: End
	fileprivate let end: End

	private func length(at share: Double) -> Double { start.length + (end.length - start.length) * share }

	/// Part du tracé parcourue, de 0 à 1.
	func progress(at share: Double) -> Double { length(at: share) / (path.lengths.last ?? 1) }

	/// L'écart au tracé passe de celui du départ à celui de l'arrivée : ni l'un ni l'autre ne sont déplacés.
	func coordinate(at share: Double) -> CLLocationCoordinate2D {
		let point = path.point(atLength: length(at: share))
		return MKMapPoint(point + start.offset + (end.offset - start.offset) * share).coordinate
	}
}

nonisolated extension JourneyPath {
	/// Au-delà, en mètres, un point n'est pas sur le tracé.
	private static let tolerance = 30.0
	/// Un trajet plus long ne se déroule pas en une seconde : c'est un retour après une longue absence.
	private static let longestGlide = 1000.0

	/// Rien si l'un des deux points est hors du tracé, ou si le suivre obligerait à un détour que le véhicule n'a pas fait.
	func glide(from a: CLLocationCoordinate2D, to b: CLLocationCoordinate2D) -> PathGlide? {
		let meter = MKMapPointsPerMeterAtLatitude(b.latitude)
		let (a, b) = (MKMapPoint(a).vector, MKMapPoint(b).vector)
		let straight = (b - a).length
		guard straight > meter else { return nil }
		let (starts, ends) = (passages(near: a, within: Self.tolerance * meter), passages(near: b, within: Self.tolerance * meter))
		// Un tracé peut repasser au même endroit : le plus court chemin est celui du même passage.
		let pairs = starts.flatMap { start in ends.map { (start: start, end: $0) } }
		guard let (start, end) = pairs.min(by: { abs($0.end.length - $0.start.length) < abs($1.end.length - $1.start.length) }) else { return nil }
		let length = abs(end.length - start.length)
		guard length <= Self.longestGlide * meter, length <= 3 * straight + 50 * meter else { return nil }
		return .init(path: self, start: start, end: end)
	}

	/// Le plus proche point de chaque passage du tracé à portée.
	private func passages(near point: SIMD2<Double>, within reach: Double) -> [PathGlide.End] {
		var passages: [PathGlide.End] = []
		var best: PathGlide.End?
		for index in points.indices.dropFirst() {
			let (a, b) = (points[index - 1], points[index])
			let ratio = point.ratio(alongSegment: a, b)
			let offset = point - (a + (b - a) * ratio)
			if offset.length <= reach {
				if offset.length < best?.offset.length ?? .infinity {
					best = .init(length: lengths[index - 1] + ratio * (lengths[index] - lengths[index - 1]), offset: offset)
				}
			} else if let passage = best {
				passages.append(passage)
				best = nil
			}
		}
		return passages + [best].compactMap { $0 }
	}

	fileprivate func point(atLength length: Double) -> SIMD2<Double> {
		guard let index = lengths.firstIndex(where: { $0 >= length }), index > 0 else { return length > 0 ? points[points.count - 1] : points[0] }
		let span = lengths[index] - lengths[index - 1]
		return points[index - 1] + (points[index] - points[index - 1]) * (span == 0 ? 0 : (length - lengths[index - 1]) / span)
	}
}

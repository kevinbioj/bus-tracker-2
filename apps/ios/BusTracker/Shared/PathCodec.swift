import MapKit

/// Tracés encodés par `libraries/contracts/src/line-paths.ts`.
nonisolated struct EncodedLinePath: Decodable, Sendable {
	private let v: Int
	private let segments: [String]

	var coordinates: [[CLLocationCoordinate2D]] {
		segments.map { PathCodec.points($0, factor: v == 1 ? 1e5 : 1e6) }.filter { $0.count >= 2 }
	}
}

nonisolated struct EncodedJourneyPaths: Decodable, Sendable {
	struct Path: Decodable, Sendable {
		private let points: String
		private let distances: String?

		var coordinates: [CLLocationCoordinate2D] { PathCodec.points(points, factor: 1e6) }
		func distances(count: Int) -> [Double?] { distances.map { PathCodec.distances($0, count: count) } ?? [] }
	}

	let path: Path
	let cancelled: EncodedLinePath?
}

private nonisolated enum PathCodec {
	struct Reader {
		private let bytes: [UInt8]
		private var index = 0

		init(_ text: String) { bytes = Array(text.utf8) }

		var isAtEnd: Bool { index >= bytes.count }

		/// « ! » tient lieu de distance absente.
		mutating func skipMissing() -> Bool {
			guard !isAtEnd, bytes[index] == 33 else { return false }
			index += 1
			return true
		}

		mutating func next() -> Double? {
			var result = 0
			var shift = 0
			while true {
				guard index < bytes.count, shift < 60 else { return nil }
				let byte = Int(bytes[index]) - 63
				index += 1
				result |= (byte & 0x1F) << shift
				shift += 5
				if byte < 0x20 { break }
			}
			return Double(result & 1 == 1 ? -((result + 1) / 2) : result / 2)
		}
	}

	static func points(_ encoded: String, factor: Double) -> [CLLocationCoordinate2D] {
		var reader = Reader(encoded)
		var points: [CLLocationCoordinate2D] = []
		var latitude = 0.0
		var longitude = 0.0
		while !reader.isAtEnd {
			guard let deltaLatitude = reader.next(), let deltaLongitude = reader.next() else { return [] }
			latitude += deltaLatitude
			longitude += deltaLongitude
			points.append(.init(latitude: latitude / factor, longitude: longitude / factor))
		}
		return points
	}

	static func distances(_ encoded: String, count: Int) -> [Double?] {
		var reader = Reader(encoded)
		var distance = 0.0
		return (0..<count).map { _ in
			if reader.isAtEnd || reader.skipMissing() { return nil }
			distance += reader.next() ?? 0
			return distance / 1000
		}
	}
}

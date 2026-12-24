import MapKit

/// Tracé d'une ligne dont chaque point s'écarte de l'axe de la rue pour laisser voir les lignes qui l'empruntent aussi.
nonisolated struct BundledPath: Sendable {
	struct Vertex: Sendable {
		let point: MKMapPoint
		/// Place dans le faisceau, en largeurs de trait à droite du sens du tracé ; 0 au milieu.
		let rank: Double
	}

	let vertices: [Vertex]
	let isShifted: Bool

	init(vertices: [Vertex]) {
		self.vertices = vertices
		isShifted = vertices.contains { $0.rank != 0 }
	}
}

/// Range côte à côte les lignes d'un même tronc commun, comme `line-paths-bundle.ts` sur le site.
nonisolated struct LineBundle {
	private static let maximumStep = 15.0
	private static let matchDistance = 20.0
	private static let minimumParallelCosine = cos(25 * Double.pi / 180)
	private static let minimumRunLength = 60.0
	private static let rampLength = 60.0

	/// Points en mètres.
	private struct Polyline {
		let line: Int
		let points: [SIMD2<Double>]
		let lengths: [Double]

		init(line: Int, corners: [SIMD2<Double>]) {
			var points = Array(corners.prefix(1))
			var lengths: [Double] = []
			for corner in corners.dropFirst() {
				let from = points[points.count - 1]
				let length = (corner - from).length
				if length == 0 { continue }
				let steps = max(1, Int((length / LineBundle.maximumStep).rounded(.up)))
				for step in 1...steps {
					points.append(step == steps ? corner : from + (corner - from) * (Double(step) / Double(steps)))
					lengths.append(length / Double(steps))
				}
			}
			self.line = line
			self.points = points
			self.lengths = lengths
		}
	}

	private struct Cell: Hashable {
		let x: Int
		let y: Int
	}

	/// Autre ligne, et les pas du tracé qu'elle longe : 1 dans le même sens, -1 en sens inverse, 0 ailleurs.
	private struct Companion {
		let line: Int
		var directions: [Int]
		var isAlongside: [Bool] = []
	}

	private struct Run {
		let steps: Range<Int>
		let size: Int
		let rank: Double
		let length: Double
	}

	private var polylines: [Polyline] = []
	private var grid: [Cell: [(polyline: Int, step: Int)]] = [:]

	/// Les tracés de chaque ligne ; de gauche à droite, un faisceau suit l'ordre des lignes.
	static func paths(for lines: [[[CLLocationCoordinate2D]]]) -> [[BundledPath]] {
		let latitudes = lines.joined().joined().map(\.latitude)
		guard !latitudes.isEmpty else { return lines.map { _ in [] } }
		let metersPerMapPoint = MKMetersPerMapPointAtLatitude(latitudes.reduce(0, +) / Double(latitudes.count))
		let bundle = LineBundle(lines, metersPerMapPoint: metersPerMapPoint)
		var paths = lines.map { _ in [BundledPath]() }
		for polyline in bundle.polylines {
			paths[polyline.line].append(.init(vertices: zip(polyline.points, bundle.ranks(of: polyline)).map { point, rank in
				.init(point: .init(point / metersPerMapPoint), rank: rank)
			}))
		}
		return paths
	}

	private init(_ lines: [[[CLLocationCoordinate2D]]], metersPerMapPoint: Double) {
		for (line, segments) in lines.enumerated() {
			for segment in segments {
				let corners = segment.map { MKMapPoint($0).vector * metersPerMapPoint }
				let polyline = Polyline(line: line, corners: corners)
				if !polyline.lengths.isEmpty { polylines.append(polyline) }
			}
		}
		guard lines.count > 1 else { return }
		for (index, polyline) in polylines.enumerated() {
			for step in polyline.lengths.indices {
				let (a, b) = (Self.cell(polyline.points[step]), Self.cell(polyline.points[step + 1]))
				for x in min(a.x, b.x)...max(a.x, b.x) {
					for y in min(a.y, b.y)...max(a.y, b.y) { grid[.init(x: x, y: y), default: []].append((index, step)) }
				}
			}
		}
	}

	private static func cell(_ point: SIMD2<Double>) -> Cell {
		.init(x: Int((point.x / matchDistance).rounded(.down)), y: Int((point.y / matchDistance).rounded(.down)))
	}

	private func companions(of polyline: Polyline) -> [Companion] {
		var companions: [Int: Companion] = [:]
		for (step, length) in polyline.lengths.enumerated() {
			let origin = polyline.points[step]
			let vector = polyline.points[step + 1] - origin
			let middle = origin + vector / 2
			let cell = Self.cell(middle)
			for x in cell.x - 1...cell.x + 1 {
				for y in cell.y - 1...cell.y + 1 {
					for candidate in grid[.init(x: x, y: y)] ?? [] {
						let other = polylines[candidate.polyline]
						if other.line == polyline.line { continue }
						let (a, b) = (other.points[candidate.step], other.points[candidate.step + 1])
						let cosine = vector.dot(b - a) / (length * other.lengths[candidate.step])
						if abs(cosine) < Self.minimumParallelCosine || middle.distance(toSegment: a, b) > Self.matchDistance { continue }
						companions[other.line, default: .init(line: other.line, directions: .init(repeating: 0, count: polyline.lengths.count))]
							.directions[step] = cosine > 0 ? 1 : -1
					}
				}
			}
		}
		return companions.values.map { companion in
			var companion = companion
			companion.isAlongside = Self.smoothed(companion.directions.map { $0 != 0 }, polyline.lengths)
			return companion
		}
	}

	/// Efface les séparations trop brèves pour se voir, puis les rapprochements trop brefs, comme à un croisement.
	private static func smoothed(_ flags: [Bool], _ lengths: [Double]) -> [Bool] {
		var flags = flags
		for value in [false, true] {
			var start = 0
			let original = flags
			for end in 1...original.count where end == original.count || original[end] != original[start] {
				let isInside = start > 0 && end < original.count
				if original[start] == value, isInside, lengths[start..<end].reduce(0, +) < minimumRunLength {
					for step in start..<end { flags[step] = !value }
				}
				start = end
			}
		}
		return flags
	}

	private func runs(of polyline: Polyline) -> [Run] {
		let companions = companions(of: polyline)
		let count = polyline.lengths.count
		var runs: [Run] = []
		var start = 0
		for end in 1...count where end == count || companions.contains(where: { $0.isAlongside[end] != $0.isAlongside[start] }) {
			let steps = start..<end
			let present = companions.filter { $0.isAlongside[start] }
			let size = present.count + 1
			let place = present.count { $0.line < polyline.line }
			// Toutes les lignes du faisceau se rangent selon le sens de la première d'entre elles.
			var sign = 1.0
			if let leader = present.min(by: { $0.line < $1.line }), leader.line < polyline.line, leader.directions[steps].reduce(0, +) < 0 {
				sign = -1
			}
			runs.append(.init(
				steps: steps, size: size, rank: sign * (Double(place) - Double(size - 1) / 2), length: polyline.lengths[steps].reduce(0, +)))
			start = end
		}
		return runs
	}

	/// Place de chaque point. D'un faisceau à l'autre, la ligne se décale peu à peu, là où elles sont le moins nombreuses.
	private func ranks(of polyline: Polyline) -> [Double] {
		let runs = runs(of: polyline)
		var ranks = [Double](repeating: 0, count: polyline.points.count)
		for (index, run) in runs.enumerated() {
			let previous = index > 0 && run.size <= runs[index - 1].size ? runs[index - 1].rank : run.rank
			let next = index + 1 < runs.count && run.size < runs[index + 1].size ? runs[index + 1].rank : run.rank
			let ramp = min(Self.rampLength, run.length / 2)
			var distance = 0.0
			for vertex in run.steps.lowerBound...run.steps.upperBound {
				let remaining = max(0, run.length - distance)
				ranks[vertex] =
					if distance < ramp { previous + (run.rank - previous) * distance / ramp }
					else if remaining < ramp { next + (run.rank - next) * remaining / ramp }
					else { run.rank }
				if vertex < run.steps.upperBound { distance += polyline.lengths[vertex] }
			}
		}
		return ranks
	}
}

nonisolated extension BundledPath {
	/// Tracé décalé pour une échelle donnée, en points de la carte. Les détails trop fins pour s'y voir sont retirés :
	/// écartés de l'axe, les virages serrés formeraient des boucles.
	func points(spacing: Double, tolerance: Double) -> [MKMapPoint] {
		guard isShifted else { return vertices.map(\.point) }
		let vertices = simplified(spacing: spacing, tolerance: tolerance)
		let points = vertices.map(\.point.vector)
		let normals = zip(points, points.dropFirst()).map { a, b in
			let vector = (b - a) / max((b - a).length, .leastNormalMagnitude)
			return SIMD2(-vector.y, vector.x)
		}
		return vertices.indices.map { index in
			let before = normals[max(0, index - 1)]
			let after = normals[min(normals.count - 1, index)]
			let sum = before + after
			// Dans un angle, l'écart se mesure le long de la bissectrice ; borné, sinon un demi-tour partirait à l'infini.
			let shift = sum.length < 1 ? after : sum * (2 / sum.dot(sum))
			return .init(points[index] + shift * (vertices[index].rank * spacing))
		}
	}

	/// Algorithme de Douglas-Peucker, où l'écart à l'axe compte comme une troisième dimension.
	private func simplified(spacing: Double, tolerance: Double) -> [Vertex] {
		guard vertices.count > 2 else { return vertices }
		let points = vertices.map { SIMD3($0.point.x, $0.point.y, $0.rank * spacing) }
		var isKept = [Bool](repeating: false, count: points.count)
		isKept[0] = true
		isKept[points.count - 1] = true
		var pending = [0..<points.count - 1]
		while let range = pending.popLast() {
			let (a, b) = (points[range.lowerBound], points[range.upperBound])
			var farthest = (index: 0, distance: tolerance)
			for index in range.dropFirst() {
				let distance = points[index].distance(toSegment: a, b)
				if distance > farthest.distance { farthest = (index, distance) }
			}
			if farthest.index == 0 { continue }
			isKept[farthest.index] = true
			pending.append(range.lowerBound..<farthest.index)
			pending.append(farthest.index..<range.upperBound)
		}
		return zip(vertices, isKept).filter(\.1).map(\.0)
	}
}

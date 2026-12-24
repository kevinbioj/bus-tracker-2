nonisolated struct Girouette: Decodable, Equatable, Sendable {
	struct Dimensions: Decodable, Equatable, Sendable {
		var height: Double = 17
		var rnWidth: Double = 32
		var destinationWidth: Double = 160
	}

	struct Bitmap: Decodable, Equatable, Sendable {
		let palette: [String]
		let rows: [String]
	}

	struct RouteNumber: Decodable, Equatable, Sendable {
		var text: String
		var bitmap: Bitmap?
		var font: String?
		@Defaulted var flash = false
		@Defaulted var scroll = false
		var spacing: Double?
		var backgroundColor: String?
		var outlineColor: String?
		var textColor: String?
		var halfPattern: String?
	}

	struct TextLine: Decodable, Equatable, Sendable {
		var text: String
		var font: String?
		@Defaulted var flash = false
		@Defaulted var scroll = false
		@Defaulted var inverted = false
		var spacing: Double?
	}

	/// Une page est une ligne, une liste de lignes ou un dessin.
	enum Page: Decodable, Equatable, Sendable {
		case lines([TextLine])
		case bitmap(Bitmap, flash: Bool)

		private struct Drawing: Decodable {
			let bitmap: Bitmap
			@Defaulted var flash: Bool
		}

		init(from decoder: any Decoder) throws {
			let container = try decoder.singleValueContainer()
			if let lines = try? container.decode([TextLine].self) {
				self = .lines(lines)
			} else if let drawing = try? container.decode(Drawing.self) {
				self = .bitmap(drawing.bitmap, flash: drawing.flash)
			} else {
				self = .lines([try container.decode(TextLine.self)])
			}
		}
	}

	var dimensions: Dimensions?
	var ledColor: String?
	var routeNumber: RouteNumber?
	@Defaulted var pages: [Page] = []

	static let off = Girouette()
}

nonisolated extension Girouette {
	/// Girouette par défaut d'une course sans girouette personnalisée, d'après `vehicle-girouette.tsx`.
	static func automatic(line: Line?, destination: String) -> Girouette {
		let routeNumber = line.map { line in
			let number = line.shortNumber
			let outline: String? =
				switch (line.textColor?.uppercased(), line.color) {
				case ("FFFFFF", .some): "000000"
				case (nil, nil): nil
				default: "FFFFFF"
				}
			return RouteNumber(
				text: number, font: number.count <= 3 ? "1508SUPX" : "1407SUPX", scroll: number.count >= 5,
				spacing: number.count >= 4 ? 0 : 1, backgroundColor: line.color, outlineColor: outline, textColor: line.textColor)
		}
		let font = destination.count <= 17 ? "1508SUPX" : destination.count <= 20 ? "1507SUPX" : "1407SUPX"
		return .init(routeNumber: routeNumber, pages: [.lines([.init(text: destination, font: font, scroll: destination.count >= 23)])])
	}
}

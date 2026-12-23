import CoreText
import Foundation

/// Police d'une girouette, mesurée en diodes.
struct LedFont {
	private static let all = [
		LedFont("0808B2E1", height: 8, spacing: 1),
		LedFont("1310C2E1", height: 13, spacing: 2),
		LedFont("1508C2E1", height: 15, spacing: 2),
		LedFont("1510N2E1", height: 15, spacing: 2),
		LedFont("1513B3E1", height: 15, spacing: 2),
		LedFont("0505SUPX", height: 5, spacing: 1, outlineSpacing: 2),
		LedFont("1107SUPX", height: 11, spacing: 1, outlineSpacing: 2),
		LedFont("1407SUPX", height: 14, spacing: 1, outlineSpacing: 2),
		LedFont("1507SUPX", height: 15, spacing: 1, outlineSpacing: 2),
		LedFont("1508SUPX", height: 15, spacing: 1, outlineSpacing: 2),
		LedFont("1710SUPX", height: 17, spacing: 2, outlineSpacing: 2),
		LedFont("14LUPLAN", height: 14, spacing: 1),
		LedFont("LUMIPLAN-2", height: 8, spacing: 1),
		LedFont("LUMIPLAN-A", height: 16, spacing: 1),
		LedFont("DUHAMEL-24-22-2", height: 22, spacing: 2),
		LedFont("METRO", height: 16, spacing: 0),
		LedFont("1510N2E1-TCAR", height: 15, spacing: 2),
		LedFont("1513B3E1-TCAR", height: 15, spacing: 2),
		LedFont("17SYMBOLS", height: 17, spacing: 2),
	]

	private static let byName = Dictionary(uniqueKeysWithValues: all.map { ($0.name, $0) })
	private static var descriptors: [String: CTFontDescriptor] = [:]

	private let name: String
	let height: Double
	let spacing: Double
	/// Espace à ajouter entre les lettres quand elles sont détourées.
	let outlineSpacing: Double

	private init(_ name: String, height: Double, spacing: Double, outlineSpacing: Double = 0) {
		self.name = name
		self.height = height
		self.spacing = spacing
		self.outlineSpacing = outlineSpacing
	}

	/// `fallback` sert aussi quand la police demandée est inconnue de l'app.
	static func named(_ name: String?, fallback: String) -> LedFont { name.flatMap { byName[$0] } ?? byName[fallback]! }

	var font: CTFont {
		if Self.descriptors[name] == nil, let url = Bundle.main.url(forResource: name, withExtension: "ttf"),
			let found = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor]
		{
			Self.descriptors[name] = found.first
		}
		return CTFontCreateWithFontDescriptor(Self.descriptors[name]!, height, nil)
	}
}

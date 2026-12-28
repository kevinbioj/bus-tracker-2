import CryptoKit
import Foundation

nonisolated extension String {
	var capitalizedFirst: String { prefix(1).uppercased() + dropFirst() }

	var digest: String { SHA256.hash(data: Data(utf8)).map { String(format: "%02x", $0) }.joined() }

	/// « 9 » précède « 10 ».
	func isOrdered(before other: String) -> Bool { localizedStandardCompare(other) == .orderedAscending }

	/// Sans casse ni accents. Apostrophes droites : les claviers en saisissent de courbes, les noms publiés ont les deux.
	private var folded: String {
		folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil).replacing("’", with: "'")
	}

	func matches(_ query: String) -> Bool {
		let text = folded
		return query.folded.split(separator: " ").allSatisfy { text.contains($0) }
	}

	/// Mots comparables d'un texte à l'autre, sans casse, accents ni ponctuation. Sans article élidé non plus : le « d » de
	/// « d'agglomération » se confondrait avec la ligne D.
	var searchWords: [String] {
		folded
			.replacing(/\b[dl]'/, with: "")
			.split { !$0.isLetter && !$0.isNumber }
			.map(String.init)
	}

	var plainText: String {
		replacing(/(?i)<(br|\/p|\/li|\/h\d|\/div)[^>]*>/, with: "\n")
			.replacing(/(?i)<li[^>]*>/, with: "• ")
			.replacing(/<[^>]+>/, with: "")
			.decodingEntities
			.replacing(/\n{3,}/, with: "\n\n")
			.trimmingCharacters(in: .whitespacesAndNewlines)
	}

	var decodingEntities: String {
		var text = replacing(/&#(\d+);/) { match in
			UInt32(match.1).flatMap(Unicode.Scalar.init).map { String(Character($0)) } ?? ""
		}
		for (entity, character) in [
			("&nbsp;", "\u{A0}"), ("&lt;", "<"), ("&gt;", ">"), ("&quot;", "\""), ("&apos;", "'"), ("&rsquo;", "’"), ("&eacute;", "é"),
			("&egrave;", "è"), ("&agrave;", "à"), ("&ecirc;", "ê"), ("&ccedil;", "ç"), ("&ocirc;", "ô"), ("&euro;", "€"),
		] { text = text.replacingOccurrences(of: entity, with: character) }
		return text.replacing("&amp;", with: "&")
	}
}

/// « 1 véhicule », « 3 véhicules » : en français, zéro est au singulier.
nonisolated func counted(_ count: Int, _ singular: String, _ plural: String) -> String {
	"\(count) \(count < 2 ? singular : plural)"
}

nonisolated extension Double {
	/// Distance en mètres : « 350 m », « 1,2 km ».
	var distanceLabel: String {
		let rounded = Int((self / 10).rounded() * 10)
		return rounded < 1000 ? "\(rounded) m" : String(format: "%.1f km", locale: .current, self / 1000)
	}
}

nonisolated extension Sequence {
	func uniqued(by key: KeyPath<Element, some Hashable>) -> [Element] {
		var seen: Set<AnyHashable> = []
		return filter { seen.insert(AnyHashable($0[keyPath: key])).inserted }
	}
}

import Foundation

nonisolated extension String {
	var capitalizedFirst: String { prefix(1).uppercased() + dropFirst() }

	func matches(_ query: String) -> Bool {
		query.split(separator: " ").allSatisfy {
			range(of: $0, options: [.caseInsensitive, .diacriticInsensitive]) != nil
		}
	}

	/// Texte d'un contenu HTML venu d'un producteur ou d'un contributeur.
	func plainText(line: (Int) -> String? = { _ in nil }) -> String {
		var text = replacing(/(?i)<(br|\/p|\/li|\/h\d|\/div)[^>]*>/, with: "\n")
			.replacing(/(?i)<li[^>]*>/, with: "• ")
			.replacing(/<[^>]+>/, with: "")
			.replacing(/\{\{line:(\d+)\}\}/) { match in Int(match.1).flatMap(line) ?? "de la ligne" }
			.replacing(/\{\{[^}]+\}\}/, with: "")
		text = text.replacing(/&#(\d+);/) { match in
			UInt32(match.1).flatMap(Unicode.Scalar.init).map { String(Character($0)) } ?? ""
		}
		for (entity, character) in [
			("&nbsp;", "\u{A0}"), ("&lt;", "<"), ("&gt;", ">"), ("&quot;", "\""), ("&apos;", "'"), ("&rsquo;", "’"), ("&eacute;", "é"),
			("&egrave;", "è"), ("&agrave;", "à"), ("&ecirc;", "ê"), ("&ccedil;", "ç"), ("&ocirc;", "ô"), ("&euro;", "€"),
		] { text = text.replacingOccurrences(of: entity, with: character) }
		return text.replacing("&amp;", with: "&").replacing(/\n{3,}/, with: "\n\n").trimmingCharacters(in: .whitespacesAndNewlines)
	}
}

/// « 1 véhicule », « 3 véhicules » : en français, zéro est au singulier.
nonisolated func counted(_ count: Int, _ singular: String, _ plural: String) -> String {
	"\(count) \(count < 2 ? singular : plural)"
}

nonisolated extension Sequence {
	func uniqued(by key: KeyPath<Element, some Hashable>) -> [Element] {
		var seen: Set<AnyHashable> = []
		return filter { seen.insert(AnyHashable($0[keyPath: key])).inserted }
	}
}

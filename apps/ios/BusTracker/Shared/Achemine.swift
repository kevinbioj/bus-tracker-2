import SwiftUI

/// Police de la version web, aux tailles de texte d'iOS. Elle n'a que deux graisses, et ses chiffres ont tous
/// la même chasse. Les pictogrammes gardent la police du système, dont ils suivent la graisse.
extension Font {
	static func achemine(_ style: TextStyle, bold: Bool = false) -> Font {
		.custom(UIFont.achemineName(bold: bold), size: size(of: style), relativeTo: style)
	}

	static func achemine(fixedSize: CGFloat, bold: Bool = false) -> Font {
		.custom(UIFont.achemineName(bold: bold), fixedSize: fixedSize)
	}

	private static func size(of style: TextStyle) -> CGFloat {
		switch style {
		case .largeTitle: 34
		case .title: 28
		case .title2: 22
		case .title3: 20
		case .callout: 16
		case .subheadline: 15
		case .footnote: 13
		case .caption: 12
		case .caption2: 11
		default: 17
		}
	}
}

extension UIFont {
	fileprivate static func achemineName(bold: Bool) -> String { bold ? "AchemineBold" : "Achemine" }

	static func achemine(size: CGFloat, bold: Bool = false) -> UIFont {
		UIFont(name: achemineName(bold: bold), size: size) ?? .systemFont(ofSize: size, weight: bold ? .bold : .regular)
	}
}

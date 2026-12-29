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

/// `Section(_:content:)` n'offre pas de choisir la police de son titre.
extension Section where Parent == Text, Content: View, Footer == EmptyView {
	init(title: LocalizedStringKey, @ViewBuilder content: () -> Content) {
		self.init(content: content, header: { Text(title).sectionTitle() })
	}
}

extension Section where Parent == Text, Content: View, Footer == Text {
	init(title: LocalizedStringKey, footer: LocalizedStringKey, @ViewBuilder content: () -> Content) {
		self.init(content: content, header: { Text(title).sectionTitle() }, footer: { Text(footer).font(.achemine(.footnote)) })
	}
}

extension Text {
	fileprivate func sectionTitle() -> Text { font(.achemine(.headline, bold: true)) }
}

extension UIFont {
	fileprivate static func achemineName(bold: Bool) -> String { bold ? "AchemineBold" : "Achemine" }

	static func achemine(size: CGFloat, bold: Bool = false) -> UIFont {
		UIFont(name: achemineName(bold: bold), size: size) ?? .systemFont(ofSize: size, weight: bold ? .bold : .regular)
	}

	#if !os(watchOS)
	/// Ce que SwiftUI laisse à UIKit : barres de navigation et d'onglets, sélecteurs.
	static func applyAchemine() {
		let navigationBar = UINavigationBar.appearance()
		navigationBar.titleTextAttributes = [.font: achemine(size: 17, bold: true)]
		navigationBar.largeTitleTextAttributes = [.font: achemine(size: 34, bold: true)]
		let tabBar = UITabBarAppearance()
		for state in [tabBar.stackedLayoutAppearance.normal, tabBar.stackedLayoutAppearance.selected] {
			state.titleTextAttributes = [.font: achemine(size: 10, bold: true)]
		}
		UITabBar.appearance().standardAppearance = tabBar
		UISegmentedControl.appearance().setTitleTextAttributes([.font: achemine(size: 13, bold: true)], for: .normal)
	}
	#endif
}

import SwiftUI

extension UIFont {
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

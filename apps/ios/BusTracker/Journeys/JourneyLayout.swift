import SwiftUI

struct JourneyLayout<Header: View, Content: View>: View {
	@ViewBuilder let header: Header
	@ViewBuilder let content: Content

	var body: some View {
		// L'en-tête est hors de la vue défilante, et pas seulement par-dessus : le tirer redimensionne la feuille.
		VStack(spacing: 0) {
			VStack(alignment: .leading, spacing: 12) { header }
				.padding(.horizontal, 16)
				.padding(.top, 8)
				.padding(.bottom, 12)
				.contentShape(.rect)
			content
		}
	}
}

struct ShowLineButton: View {
	let line: Line
	@Environment(AppModel.self) private var model

	var body: some View {
		ActionButton(title: "Voir la ligne", symbol: "point.topleft.down.to.point.bottomright.curvepath") { model.showAlone(line) }
	}
}

import SwiftUI

/// Carte pleine largeur aux couleurs d'une ligne, comme dans les listes de la version web.
struct ColoredCard<Content: View>: View {
	enum Size {
		case regular, compact(minHeight: CGFloat)
	}

	let line: Line?
	var size = Size.regular
	@ViewBuilder let content: Content

	var body: some View {
		let (minHeight, padding, radius): (CGFloat, CGFloat, CGFloat) =
			switch size {
			case .regular: (56, 4, 12)
			case .compact(let minHeight): (minHeight, 0, 9)
			}
		content
			.frame(maxWidth: .infinity, minHeight: minHeight, alignment: .leading)
			.padding(.horizontal, 12)
			.padding(.vertical, padding)
			.foregroundStyle(line.map { Color($0.colors.foreground) } ?? .primary)
			.background(
				line.map { Color($0.colors.background) } ?? Color(.secondarySystemFill), in: .rect(cornerRadius: radius))
	}
}

extension View {
	func cardRow(gap: CGFloat = 6) -> some View {
		listRowInsets(.init(top: gap / 2, leading: 16, bottom: gap / 2, trailing: 16)).listRowSeparator(.hidden).listRowBackground(Color.clear)
	}

	/// Lien de navigation sans le chevron, qui sortirait de la carte colorée.
	func linked(to route: Route) -> some View {
		background { NavigationLink(value: route) { EmptyView() }.opacity(0) }
	}
}

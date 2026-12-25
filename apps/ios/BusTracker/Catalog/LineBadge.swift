import SwiftUI

struct LineBadge: View {
	let line: Line?
	var height: CGFloat = 28
	var maxWidth: CGFloat = 88

	var body: some View {
		if let line, let href = line.cartridgeHref {
			RemotePicture(href: href) { pill }
				.frame(maxWidth: maxWidth, alignment: .leading)
				.frame(height: height)
				.fixedSize(horizontal: true, vertical: false)
				.accessibilityLabel(line.label)
		} else {
			pill
		}
	}

	private var pill: some View { LinePill(line: line, height: height, maxWidth: maxWidth) }
}

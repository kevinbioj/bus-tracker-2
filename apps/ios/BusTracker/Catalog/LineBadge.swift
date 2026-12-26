import SwiftUI

struct LineBadge: View {
	let line: Line?
	let height: CGFloat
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

struct LineLabel: View {
	let line: Line
	var subtitle: String?

	var body: some View {
		HStack(spacing: 12) {
			LineBadge(line: line, height: 30).frame(minWidth: 56, alignment: .leading)
			VStack(alignment: .leading, spacing: 1) {
				Text(line.label).font(.achemine(.subheadline, bold: true)).lineLimit(1)
				if let subtitle { Text(subtitle).font(.achemine(.caption)).foregroundStyle(.secondary).lineLimit(1) }
			}
			Spacer(minLength: 0)
		}
	}
}

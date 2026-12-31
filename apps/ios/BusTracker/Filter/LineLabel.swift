import SwiftUI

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

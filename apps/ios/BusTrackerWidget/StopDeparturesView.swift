import SwiftUI

struct StopDeparturesView: View {
	let entry: DeparturesEntry
	let isSmall: Bool
	@ScaledMetric(relativeTo: .subheadline) private var singleRowHeight = 22.0
	@ScaledMetric(relativeTo: .footnote) private var stackedRowHeight = 32.0

	var body: some View {
		BoardLayout(entry: entry, isSmall: isSmall, headerSpacing: 6) { board in
			Text(board.stopName).font(.achemine(isSmall ? .footnote : .headline, bold: true)).lineLimit(1).widgetAccentable()
		} rows: { board in
			passages(board)
		}
	}

	@ViewBuilder private func passages(_ board: Board) -> some View {
		let upcoming = board.upcoming(at: entry.date)
		if upcoming.isEmpty {
			NoDeparture(end: board.end)
		} else {
			FittingRows(items: upcoming, rowHeight: isSmall ? stackedRowHeight : singleRowHeight) { passage in
				PassageRow(
					passage: passage, label: entry.time(of: passage), isRealtime: entry.isRealtime(passage, on: board), isStacked: isSmall)
			}
		}
	}
}

private struct PassageRow: View {
	let passage: Passage
	let label: TimeText
	let isRealtime: Bool
	let isStacked: Bool

	var body: some View {
		Group {
			if isStacked {
				VStack(alignment: .leading, spacing: 1) {
					HStack(spacing: 4) {
						pill(height: 17)
						platform
						Spacer(minLength: 0)
						time
					}
					destination.font(.achemine(.caption2)).foregroundStyle(.secondary)
				}
			} else {
				HStack(spacing: 8) {
					pill(height: LineMark.maximumSize.height)
					destination.font(.achemine(.subheadline))
					Spacer(minLength: 0)
					platform
					time
				}
			}
		}
		.accessibilityElement(children: .combine)
	}

	private func pill(height: CGFloat) -> some View { LineMark(line: passage.line, height: height, maxWidth: LineMark.maximumSize.width) }

	private var destination: some View {
		HStack(spacing: 4) {
			if let code = passage.departure.missionCode { Text(code).fontDesign(.monospaced).fontWeight(.bold).fixedSize() }
			Text(passage.departure.headsign)
		}
		.lineLimit(1)
	}

	@ViewBuilder private var platform: some View {
		if let code = passage.departure.platformName { PlatformMark(code: code) }
	}

	private var time: some View {
		TimeLabel(departure: passage.departure, time: label, isRealtime: isRealtime)
			.font(.achemine(isStacked ? .footnote : .subheadline, bold: true))
	}
}

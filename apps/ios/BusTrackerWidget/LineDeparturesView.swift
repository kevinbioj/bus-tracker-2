import SwiftUI

struct LineDeparturesView: View {
	let entry: DeparturesEntry
	let isSmall: Bool
	@ScaledMetric(relativeTo: .subheadline) private var singleRowHeight = 19.0
	@ScaledMetric(relativeTo: .footnote) private var stackedRowHeight = 32.0
	@ScaledMetric(relativeTo: .subheadline) private var minutesWidth = 30.0
	@ScaledMetric(relativeTo: .subheadline) private var hoursWidth = 50.0

	var body: some View {
		BoardLayout(entry: entry, isSmall: isSmall, headerSpacing: isSmall ? 5 : 8) { board in
			if let line = board.line {
				let size = isSmall ? CGSize(width: 44, height: 18) : LineMark.maximumSize
				LineMark(line: line, height: size.height, maxWidth: size.width)
			}
			Text(board.stopName)
				.font(.achemine(isSmall ? .footnote : .headline, bold: true))
				.lineLimit(1)
				.minimumScaleFactor(0.8)
				.widgetAccentable()
		} rows: { board in
			destinations(board)
		}
	}

	@ViewBuilder private func destinations(_ board: Board) -> some View {
		let destinations = board.destinations(at: entry.date)
		if destinations.isEmpty {
			NoDeparture(end: board.end)
		} else {
			let widths = [
				width(of: destinations.filter { $0.passages.count == 2 }.map { $0.passages[0] }),
				width(of: destinations.compactMap(\.passages.last)),
			]
			FittingRows(items: destinations, rowHeight: isSmall ? stackedRowHeight : singleRowHeight) { destination in
				row(destination, on: board, widths: widths.suffix(destination.passages.count))
					.accessibilityElement(children: .combine)
			}
		}
	}

	private func width(of passages: [Passage]) -> Double {
		let hasHours = passages.contains { !TimeLabel.label($0.departure, at: entry.date).isInMinutes }
		return hasHours ? hoursWidth : minutesWidth
	}

	@ViewBuilder private func row(_ destination: Board.Destination, on board: Board, widths: ArraySlice<Double>) -> some View {
		let times = HStack(spacing: 6) {
			ForEach(Array(zip(destination.passages, widths)), id: \.0.id) { passage, width in
				TimeLabel(departure: passage.departure, date: entry.date, isRealtime: entry.isRealtime(passage, on: board))
					.frame(width: width, alignment: .trailing)
			}
		}
		if isSmall {
			VStack(alignment: .leading, spacing: 1) {
				Text(destination.name).font(.achemine(.caption)).foregroundStyle(.secondary).lineLimit(1)
				times.font(.achemine(.footnote, bold: true)).frame(maxWidth: .infinity, alignment: .trailing)
			}
		} else {
			HStack(spacing: 6) {
				Text(destination.name).font(.achemine(.subheadline)).lineLimit(1)
				Spacer(minLength: 0)
				times.font(.achemine(.subheadline, bold: true))
			}
		}
	}
}

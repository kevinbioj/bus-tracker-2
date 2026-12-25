import SwiftUI

/// Les prochains départs, toutes lignes confondues.
struct StopDeparturesView: View {
	let entry: DeparturesEntry
	let isSmall: Bool
	@ScaledMetric(relativeTo: .subheadline) private var singleRowHeight = 22.0
	@ScaledMetric(relativeTo: .footnote) private var stackedRowHeight = 32.0

	var body: some View {
		if case .board(let board) = entry.content {
			VStack(alignment: .leading, spacing: 6) {
				header(board)
				passages(board).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
			}
		} else {
			Hint(entry: entry)
		}
	}

	private func header(_ board: Board) -> some View {
		HStack(spacing: 6) {
			Text(board.stopName).font(.achemine(isSmall ? .footnote : .headline, bold: true)).lineLimit(1).widgetAccentable()
			if let code = board.platformCode { PlatformMark(code: code) }
			Spacer(minLength: 0)
			RefreshButton(loadedAt: isSmall ? nil : board.loadedAt)
		}
	}

	@ViewBuilder private func passages(_ board: Board) -> some View {
		let upcoming = board.upcoming(at: entry.date)
		if upcoming.isEmpty {
			NoDeparture()
		} else {
			FittingRows(items: upcoming, rowHeight: isSmall ? stackedRowHeight : singleRowHeight) { passage in
				PassageRow(
					passage: passage, date: entry.date, isRealtime: entry.isRealtime(passage, on: board),
					// Le quai choisi figure déjà dans l'en-tête.
					platformCode: board.platformCode == nil ? passage.departure.platformName : nil, isStacked: isSmall)
			}
		}
	}
}

private struct PassageRow: View {
	let passage: Passage
	let date: Date
	let isRealtime: Bool
	let platformCode: String?
	/// Destination sous la ligne : côte à côte, un petit widget n'aurait de place pour aucune des deux.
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
					pill(height: 22)
					destination.font(.achemine(.subheadline))
					Spacer(minLength: 0)
					platform
					time
				}
			}
		}
		.accessibilityElement(children: .combine)
	}

	private func pill(height: CGFloat) -> some View { LineMark(line: passage.line, height: height, maxWidth: 64) }

	private var destination: some View {
		HStack(spacing: 4) {
			if let code = passage.departure.missionCode { Text(code).fontDesign(.monospaced).fontWeight(.bold).fixedSize() }
			Text(passage.destination)
		}
		.lineLimit(1)
	}

	@ViewBuilder private var platform: some View {
		if let platformCode { PlatformMark(code: platformCode) }
	}

	private var time: some View {
		TimeLabel(departure: passage.departure, date: date, isRealtime: isRealtime)
			.font(.achemine(isStacked ? .footnote : .subheadline, bold: true))
	}
}

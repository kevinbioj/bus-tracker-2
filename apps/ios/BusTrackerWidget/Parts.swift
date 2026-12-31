import AppIntents
import SwiftUI
import WidgetKit

struct BoardLayout<Header: View, Rows: View>: View {
	let entry: DeparturesEntry
	let isSmall: Bool
	let headerSpacing: Double
	@ViewBuilder let header: (Board) -> Header
	@ViewBuilder let rows: (Board) -> Rows

	var body: some View {
		if case .board(let board) = entry.content {
			VStack(alignment: .leading, spacing: 6) {
				HStack(spacing: headerSpacing) {
					header(board)
					Spacer(minLength: 0)
					RefreshButton(age: isSmall ? nil : entry.age(of: board), isStale: entry.isStale(board))
				}
				// Au-dessus des rangs, sur lesquels déborde la zone de toucher du bouton.
				.zIndex(1)
				rows(board).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
			}
		} else {
			Hint(entry: entry)
		}
	}
}

struct LineMark: View {
	static let maximumSize = CGSize(width: 64, height: 22)

	let number: String
	let colors: LineColors
	let label: String
	let picture: UIImage?
	let height: CGFloat
	let maxWidth: CGFloat

	var body: some View {
		Group {
			if let picture {
				Image(uiImage: picture)
					.resizable()
					.widgetAccentedRenderingMode(.desaturated)
					.scaledToFit()
					.frame(maxWidth: maxWidth, alignment: .leading)
					.frame(height: height)
					.fixedSize(horizontal: true, vertical: false)
			} else {
				TintablePill(text: number, height: height) {
					LinePill(number: number, colors: colors, label: label, height: height, maxWidth: maxWidth)
				}
			}
		}
		.accessibilityLabel(label)
	}
}

extension LineMark {
	init(line: PicturedLine, height: CGFloat, maxWidth: CGFloat) {
		self.init(
			number: line.line.shortNumber, colors: line.line.colors, label: line.line.label, picture: line.picture,
			height: height, maxWidth: maxWidth)
	}
}

struct PlatformMark: View {
	let code: String

	var body: some View {
		TintablePill(text: code, height: 18) { PlatformBadge(code: code) }.fixedSize().accessibilityLabel("Quai \(code)")
	}
}

/// Pastille d'une ligne ou d'un quai. Teinté, un widget n'a plus qu'une couleur : un numéro posé sur un fond opaque y
/// disparaîtrait.
private struct TintablePill<Colored: View>: View {
	let text: String
	let height: CGFloat
	@ViewBuilder let colored: Colored
	@Environment(\.widgetRenderingMode) private var renderingMode

	var body: some View {
		if renderingMode == .fullColor {
			colored
		} else {
			Text(text)
				.font(.achemine(fixedSize: height * 0.62, bold: true))
				.lineLimit(1)
				.padding(.horizontal, 5)
				.frame(minWidth: height * 1.15, minHeight: height, maxHeight: height)
				.background(.primary.opacity(0.2), in: .rect(cornerRadius: 5))
				.fixedSize()
		}
	}
}

struct TimeLabel: View {
	let departure: Departure
	let date: Date
	let isRealtime: Bool

	static func label(_ departure: Departure, at date: Date) -> TimeText { departure.timeLabel(WidgetSettings.current.timeFormat, now: date) }

	var body: some View {
		let label = Self.label(departure, at: date)
		TimeMark(text: label.value, spokenText: label.text, isRealtime: isRealtime, isStruck: departure.isSkipped)
			.foregroundStyle(isRealtime || !departure.isRealtime ? departure.accent : .primary)
			.fixedSize()
	}
}

private struct Hint: View {
	let entry: DeparturesEntry

	var body: some View {
		VStack(spacing: 10) {
			Text(text).font(.achemine(.footnote)).foregroundStyle(.secondary).multilineTextAlignment(.center)
			if case .unavailable = entry.content { RefreshButton() }
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity)
	}

	private var text: String {
		if case .unconfigured(let hint) = entry.content { hint } else { String(localized: "Départs indisponibles pour le moment.") }
	}
}

struct NoDeparture: View {
	let end: Date

	var body: some View {
		Text("Aucun départ avant \(end.formatted("HH:mm")).").font(.achemine(.footnote)).foregroundStyle(.secondary).frame(maxHeight: .infinity)
	}
}

/// Autant de rangs que la hauteur le permet. `ViewThatFits` composerait chaque nombre possible, pour chaque minute : une
/// extension n'a pas droit à tant de mémoire.
struct FittingRows<Item: Identifiable, Row: View>: View {
	private static var minimumSpacing: Double { 3 }
	private static var maximumSpacing: Double { 10 }

	let items: [Item]
	let rowHeight: Double
	@ViewBuilder let row: (Item) -> Row

	var body: some View {
		GeometryReader { geometry in
			let height = geometry.size.height
			let count = min(items.count, max(1, Int((height + Self.minimumSpacing) / (rowHeight + Self.minimumSpacing))))
			let room = (height - Double(count) * rowHeight) / Double(max(1, count - 1))
			VStack(spacing: min(max(room, Self.minimumSpacing), Self.maximumSpacing)) {
				ForEach(items.prefix(count)) { row($0).frame(height: rowHeight) }
			}
		}
	}
}

struct RefreshButton: View {
	private static let touchMargin = 14.0

	var age: String?
	var isStale = false

	var body: some View {
		Button(intent: RefreshIntent()) {
			HStack(spacing: 7) {
				if let age {
					HStack(spacing: 3) {
						Image(systemName: "clock").font(.caption2)
						Text(age).font(.achemine(.caption))
					}
				}
				Image(systemName: "arrow.clockwise").font(.caption2.bold())
			}
			.foregroundStyle(isStale ? AnyShapeStyle(Color.doubtful) : AnyShapeStyle(.secondary))
			.widgetAccentable(isStale)
			.padding(Self.touchMargin)
			.contentShape(.rect)
		}
		.buttonStyle(.plain)
		.fixedSize()
		// Repris à la mise en page : la zone de toucher déborde sur ce qui entoure le bouton.
		.padding(-Self.touchMargin)
		.accessibilityLabel("Actualiser")
	}
}

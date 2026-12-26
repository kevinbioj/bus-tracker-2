import AppIntents
import SwiftUI
import WidgetKit

struct LineMark: View {
	/// Celle à laquelle `Board` prépare les pictogrammes.
	static let maximumSize = CGSize(width: 64, height: 22)

	let line: PicturedLine
	let height: CGFloat
	let maxWidth: CGFloat

	var body: some View {
		Group {
			if let picture = line.picture {
				Image(uiImage: picture)
					.resizable()
					.widgetAccentedRenderingMode(.desaturated)
					.scaledToFit()
					.frame(maxWidth: maxWidth, alignment: .leading)
					.frame(height: height)
					.fixedSize(horizontal: true, vertical: false)
			} else {
				TintablePill(text: line.line.shortNumber, height: height) {
					LinePill(line: line.line, height: height, maxWidth: maxWidth)
				}
			}
		}
		.accessibilityLabel(line.line.label)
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

	private var label: String { Self.label(departure, at: date) }

	static func isInMinutes(_ departure: Departure, at date: Date) -> Bool { label(departure, at: date).hasSuffix(Timestamp.minuteUnit) }

	private static func label(_ departure: Departure, at date: Date) -> String {
		departure.timeLabel(WidgetSettings.current.timeFormat, now: date)
	}

	var body: some View {
		TimeMark(text: label.replacing(Timestamp.minuteUnit, with: ""), spokenText: label, isRealtime: isRealtime, isStruck: departure.isSkipped)
			.foregroundStyle(isRealtime || !departure.isRealtime ? departure.accent : .primary)
			.fixedSize()
	}
}

struct Hint: View {
	let entry: DeparturesEntry

	var body: some View {
		VStack(spacing: 10) {
			Text(text).font(.achemine(.footnote)).foregroundStyle(.secondary).multilineTextAlignment(.center)
			if case .unavailable = entry.content { RefreshButton() }
		}
		.frame(maxWidth: .infinity, maxHeight: .infinity)
	}

	private var text: String {
		if case .unconfigured(let hint) = entry.content { hint } else { "Départs indisponibles pour le moment." }
	}
}

struct NoDeparture: View {
	var body: some View {
		Text("Aucun départ prochainement.").font(.achemine(.footnote)).foregroundStyle(.secondary).frame(maxHeight: .infinity)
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

/// L'heure du relevé y figure quand la place le permet : un widget n'est jamais tout à fait à jour.
struct RefreshButton: View {
	var loadedAt: Date?

	var body: some View {
		Button(intent: RefreshIntent()) {
			HStack(spacing: 4) {
				if let loadedAt { Text(loadedAt.formatted("HH:mm")).font(.achemine(.caption)) }
				Image(systemName: "arrow.clockwise").font(.caption2.bold())
			}
			.foregroundStyle(.secondary)
			.contentShape(.rect)
		}
		.buttonStyle(.plain)
		.fixedSize()
		.accessibilityLabel("Actualiser")
	}
}

import SwiftUI

struct CallsList: View {
	let journey: Journey
	let hasLeftOrigin: Bool
	let color: Color
	@Environment(AppModel.self) private var model

	var body: some View {
		TimelineView(.periodic(from: .now, by: 5)) { timeline in
			LazyVStack(spacing: 0) {
				ForEach(Array(journey.calls.enumerated()), id: \.element.stopOrder) { index, call in
					Button { model.push(.stop(call.stopRef)) } label: {
						CallRow(
							state: .init(
								call: call, isAdded: journey.isAdded, isCurrent: index == 0, isLast: index == journey.calls.count - 1, now: timeline.date),
							hasPrevious: index > 0 || hasLeftOrigin, color: color, format: model.settings.timeFormat,
							showsCode: model.settings.showStopCode)
					}
					.buttonStyle(.plain)
				}
			}
			.animation(.smooth(duration: 0.6), value: journey.calls.first?.stopOrder)
		}
	}
}

struct CallRow: View {
	let state: CallState
	/// Un arrêt précède celui-ci, affiché ou déjà desservi.
	let hasPrevious: Bool
	let color: Color
	let format: TimeFormat
	let showsCode: Bool

	private var isEmphasized: Bool { state.isBoarding || state.isLast }

	private var details: String? {
		let parts = [showsCode ? state.call.stopCode : nil, state.status].compactMap(\.self)
		return parts.isEmpty ? nil : parts.joined(separator: " • ")
	}

	var body: some View {
		HStack(spacing: 12) {
			CallTrack(state: state, isFirst: state.isCurrent, hasPrevious: hasPrevious, isLarge: isEmphasized, color: color)
			VStack(alignment: .leading, spacing: 1) {
				HStack(spacing: 5) {
					Text(state.call.stopName)
						.font(.achemine(.callout, bold: isEmphasized))
						.strikethrough(state.kind == .skipped)
						.foregroundStyle(state.kind == .skipped ? .secondary : .primary)
						.lineLimit(2)
					if let platform = state.call.platformName { PlatformBadge(code: platform) }
					if let flag = state.flag { Image(systemName: flag.symbol).font(.caption).foregroundStyle(.secondary).accessibilityLabel(flag.label) }
				}
				if let details { Text(details).font(.achemine(.caption)).foregroundStyle(.secondary) }
			}
			.padding(.vertical, 7)
			Spacer(minLength: 4)
			VStack(alignment: .trailing, spacing: 0) {
				HStack(alignment: .top, spacing: 2) {
					if state.call.departure.expected != nil { RealtimeMark() }
					Text(state.label(format)).font(.achemine(.callout, bold: true))
						.strikethrough(state.kind == .skipped && state.isAbsolute(format))
				}
				.foregroundStyle(state.accent)
				if let delay = state.delay { DelayMark(minutes: delay) }
			}
			Image(systemName: "chevron.right").font(.caption2.bold()).foregroundStyle(.tertiary)
		}
		.frame(minHeight: 44)
		.contentShape(.rect)
		.accessibilityElement(children: .combine)
	}
}

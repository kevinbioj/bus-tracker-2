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
					CallRow(
						state: .init(
							call: call, isAdded: journey.isAdded, isCurrent: index == 0, isLast: index == journey.calls.count - 1, now: timeline.date),
						hasPrevious: index > 0 || hasLeftOrigin, color: color, format: model.settings.timeFormat)
				}
			}
			.animation(.smooth(duration: 0.6), value: journey.calls.first?.stopOrder)
		}
	}
}

struct CallRow: View {
	let state: CallState
	let hasPrevious: Bool
	let color: Color
	let format: TimeFormat
	@Environment(AppModel.self) private var model

	private var details: String? {
		let parts = [model.settings.showStopCode ? state.call.stopCode : nil, state.status].compactMap(\.self)
		return parts.isEmpty ? nil : parts.joined(separator: " • ")
	}

	var body: some View {
		Button { model.push(.stop(state.call.stopRef)) } label: { row }.buttonStyle(.plain)
	}

	private var row: some View {
		HStack(spacing: 12) {
			CallTrack(state: state, isFirst: state.isCurrent, hasPrevious: hasPrevious, color: color)
			VStack(alignment: .leading, spacing: 1) {
				HStack(spacing: 5) {
					Text(state.call.stopName)
						.font(.achemine(.callout, bold: state.isEmphasized))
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
				CallTime(state: state, format: format).font(.achemine(.callout, bold: true))
				if let delay = state.delay { DelayMark(minutes: delay) }
			}
			Image(systemName: "chevron.right").font(.caption2.bold()).foregroundStyle(.tertiary)
		}
		.frame(minHeight: 44)
		.contentShape(.rect)
		.accessibilityElement(children: .combine)
	}
}

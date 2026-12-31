import SwiftUI

enum CallProgress {
	case tracked(passedCount: Int, hasEarlierCalls: Bool)
	case scheduled(boardingOrder: Int?, isCanceled: Bool)

	fileprivate var passedCount: Int? { if case .tracked(let count, _) = self { count } else { nil } }
	fileprivate var hasEarlierCalls: Bool { if case .tracked(_, let hasEarlierCalls) = self { hasEarlierCalls } else { false } }
	fileprivate var boardingOrder: Int? { if case .scheduled(let order, _) = self { order } else { nil } }
	fileprivate var isCanceled: Bool { if case .scheduled(_, let isCanceled) = self { isCanceled } else { false } }
}

struct CallRows<RowBackground: View>: View {
	let calls: [Call]
	let isAdded: Bool
	let progress: CallProgress
	let line: Line?
	let networkIds: [Int]
	@ViewBuilder let rowBackground: (_ index: Int) -> RowBackground
	@Environment(AppModel.self) private var model

	var body: some View {
		let color = line.trackColor
		let (passedCount, boardingOrder) = (progress.passedCount, progress.boardingOrder)
		let next = passedCount ?? calls.firstIndex { $0.stopOrder == boardingOrder } ?? 0
		VStack(spacing: 0) {
			TimelineView(.periodic(from: .now, by: 5)) { timeline in
				// Tous composés d'emblée : la liste s'ouvre au milieu, dont la hauteur doit être connue.
				VStack(spacing: 0) {
					ForEach(Array(calls.enumerated()), id: \.element.stopOrder) { index, call in
						let hasPassed = passedCount.map { index < $0 } ?? call.departure.best.hasPassed(at: timeline.date)
						CallRow(
							state: .init(
								call: call, lineType: line?.type, isAdded: isAdded, isJourneyCanceled: progress.isCanceled,
								isCurrent: index == passedCount ?? 0, isLast: index == calls.count - 1,
								isBoarding: call.stopOrder == boardingOrder, now: timeline.date),
							isFirst: index == 0, hasPrevious: index > 0 || progress.hasEarlierCalls, color: color,
							format: hasPassed ? .absolute : model.settings.timeFormat, fade: .init(index: index, next: next))
							.background { rowBackground(index) }
					}
				}
				.animation(.smooth(duration: 0.6), value: passedCount.flatMap { calls.dropFirst($0).first?.stopOrder })
			}
			.padding(.bottom, 8)
			if !calls.isEmpty { DataAttribution(networkIds: networkIds) }
		}
		.padding(.horizontal, 16)
	}
}

extension CallRows where RowBackground == EmptyView {
	init(calls: [Call], isAdded: Bool, progress: CallProgress, line: Line?, networkIds: [Int]) {
		self.init(calls: calls, isAdded: isAdded, progress: progress, line: line, networkIds: networkIds) { _ in }
	}
}

extension Line? {
	var trackColor: Color { map { Color($0.colors.background) } ?? .secondary }
}

extension View {
	func fadingTop() -> some View {
		mask {
			VStack(spacing: 0) {
				LinearGradient(colors: [.clear, .black], startPoint: .top, endPoint: .bottom).frame(height: 10)
				Color.black
			}
			.ignoresSafeArea()
		}
	}
}

private struct CallRow: View {
	let state: CallState
	let isFirst: Bool
	let hasPrevious: Bool
	let color: Color
	let format: TimeFormat
	let fade: CallFade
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
			CallTrack(
				kind: state.kind, isEmphasized: state.isEmphasized, isFirst: isFirst, isLast: state.isLast, hasPrevious: hasPrevious, color: color,
				fade: fade)
			// Sans l'aplatir, le verre de la feuille rend aux textes toute leur force.
			HStack(spacing: 12) { content }.compositingGroup().opacity(fade.row)
		}
		.frame(minHeight: 44)
		.contentShape(.rect)
		.accessibilityElement(children: .combine)
	}

	@ViewBuilder private var content: some View {
		VStack(alignment: .leading, spacing: 1) {
			HStack(spacing: 5) {
				CallName(name: state.call.stopName, kind: state.kind, font: .achemine(.callout, bold: state.isEmphasized))
				if let platform = state.call.platformName { PlatformBadge(code: platform) }
				CallFlagMark(state: state, font: .caption)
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
}

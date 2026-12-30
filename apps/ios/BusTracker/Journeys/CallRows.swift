import SwiftUI

struct CallRows<RowBackground: View>: View {
	let calls: [Call]
	let isAdded: Bool
	var isJourneyCanceled = false
	/// Nombre d'arrêts déjà desservis. Rien si personne ne suit la course : seule l'heure dit alors ceux qui le sont.
	var passedCount: Int?
	var boardingOrder: Int?
	var hasEarlierCalls = false
	let line: Line?
	let networkIds: [Int]
	@ViewBuilder let rowBackground: (_ index: Int) -> RowBackground
	@Environment(AppModel.self) private var model

	var body: some View {
		let color = line.map { Color($0.colors.background) } ?? .secondary
		let next = passedCount ?? calls.firstIndex { $0.stopOrder == boardingOrder } ?? 0
		VStack(spacing: 0) {
			TimelineView(.periodic(from: .now, by: 5)) { timeline in
				// Tous composés d'emblée : la liste s'ouvre au milieu, dont la hauteur doit être connue.
				VStack(spacing: 0) {
					ForEach(Array(calls.enumerated()), id: \.element.stopOrder) { index, call in
						let hasPassed = passedCount.map { index < $0 } ?? call.departure.best.hasPassed(at: timeline.date)
						CallRow(
							state: .init(
								call: call, lineType: line?.type, isAdded: isAdded, isJourneyCanceled: isJourneyCanceled,
								isCurrent: index == passedCount ?? 0, isLast: index == calls.count - 1,
								isBoarding: call.stopOrder == boardingOrder, now: timeline.date),
							isFirst: index == 0, hasPrevious: index > 0 || hasEarlierCalls, color: color,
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
	init(calls: [Call], isAdded: Bool, isJourneyCanceled: Bool, boardingOrder: Int?, line: Line?, networkIds: [Int]) {
		self.init(
			calls: calls, isAdded: isAdded, isJourneyCanceled: isJourneyCanceled, boardingOrder: boardingOrder, line: line,
			networkIds: networkIds) { _ in }
	}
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
			CallTrack(state: state, isFirst: isFirst, hasPrevious: hasPrevious, color: color, fade: fade)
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
}

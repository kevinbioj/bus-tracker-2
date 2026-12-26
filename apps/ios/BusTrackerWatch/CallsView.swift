import SwiftUI

struct CallsView: View {
	let passage: Passage
	@State private var itinerary = Itinerary()
	@Environment(NearbyModel.self) private var model
	@Environment(\.scenePhase) private var scenePhase

	/// La liste, toujours rafraîchie derrière cet écran, en sait plus que le départ touché, tant qu'il y figure.
	private var departure: Departure { model.passages.value?.first { $0.id == passage.id }?.departure ?? passage.departure }

	var body: some View {
		ScrollView {
			VStack(alignment: .leading, spacing: 12) {
				HStack(spacing: 6) {
					LinePill(line: passage.line, height: 24, maxWidth: 76).accessibilityLabel(passage.line.label)
					VStack(alignment: .leading, spacing: 1) {
						if let code = departure.missionCode { Text(code).font(.caption2.monospaced().bold()).foregroundStyle(.secondary) }
						Text(departure.destination ?? departure.stopName).font(.achemine(.subheadline, bold: true)).lineLimit(2)
					}
				}
				switch itinerary.journey {
				case .loaded(let journey): list(journey)
				case .unavailable: unavailable
				case .loading: ProgressView().frame(maxWidth: .infinity)
				}
			}
			.frame(maxWidth: .infinity, alignment: .leading)
			.padding(.horizontal, 8)
		}
		.task(id: scenePhase) { if scenePhase == .active { await itinerary.follow { departure } } }
	}

	private var unavailable: some View { Message(symbol: "bus", text: "La desserte de cette course est indisponible.") }

	private func list(_ journey: JourneyCalls) -> some View {
		TimelineView(.periodic(from: .now, by: 5)) { timeline in
			let calls = itinerary.calls(at: timeline.date)
			let hasLeftOrigin = itinerary.hasLeftOrigin(at: timeline.date)
			if calls.isEmpty { unavailable }
			VStack(spacing: 0) {
				ForEach(Array(calls.enumerated()), id: \.element.stopOrder) { index, call in
					CallRow(
						state: .init(
							call: call, isAdded: journey.isAdded, isCurrent: call.stopOrder == journey.calls.first?.stopOrder,
							isLast: index == calls.count - 1, isBoarding: call.stopOrder == itinerary.boardingOrder, now: timeline.date),
						isFirst: index == 0, hasPrevious: index > 0 || hasLeftOrigin,
						color: passage.line.color == nil ? .gray : Color(passage.line.colors.background))
				}
			}
			.animation(.smooth(duration: 0.6), value: calls.first?.stopOrder)
		}
	}
}

/// L'heure passe sous le nom de l'arrêt : côte à côte, un cadran n'aurait de place pour aucun des deux.
private struct CallRow: View {
	let state: CallState
	let isFirst: Bool
	let hasPrevious: Bool
	let color: Color

	private var isEmphasized: Bool { state.isBoarding || state.isLast }

	var body: some View {
		HStack(spacing: 8) {
			CallTrack(state: state, isFirst: isFirst, hasPrevious: hasPrevious, isLarge: isEmphasized, color: color)
			VStack(alignment: .leading, spacing: 1) {
				HStack(spacing: 5) {
					Text(state.call.stopName)
						.font(.achemine(.subheadline, bold: isEmphasized))
						.strikethrough(state.kind == .skipped)
						.foregroundStyle(state.kind == .skipped ? .secondary : .primary)
						.lineLimit(2)
					if let platform = state.call.platformName { PlatformBadge(code: platform).fixedSize() }
					if let flag = state.flag {
						Image(systemName: flag.symbol).font(.caption2).foregroundStyle(.secondary).accessibilityLabel(flag.label)
					}
				}
				HStack(spacing: 5) {
					HStack(alignment: .top, spacing: 2) {
						if state.call.departure.expected != nil { RealtimeMark() }
						Text(state.label(.auto)).font(.achemine(.footnote, bold: true))
							.strikethrough(state.kind == .skipped && state.isAbsolute(.auto))
					}
					.foregroundStyle(state.accent)
					if let delay = state.delay { DelayMark(minutes: delay) }
				}
				if let status = state.status { Text(status).font(.achemine(.caption2)).foregroundStyle(.secondary) }
			}
			.padding(.vertical, 5)
			Spacer(minLength: 0)
		}
		.fixedSize(horizontal: false, vertical: true)
		.accessibilityElement(children: .combine)
	}
}

import SwiftUI

/// Desserte d'une course suivie, ouverte sur son prochain arrêt : ceux déjà desservis se découvrent en remontant.
struct CallsList: View {
	let journey: Journey
	let path: JourneyPath?
	let color: Color
	@Environment(AppModel.self) private var model
	@State private var scheduled: [Call] = []
	/// La liste avance avec le véhicule tant qu'elle est accrochée au prochain arrêt, ce qu'elle n'est plus dès qu'on la tire.
	@State private var isHooked = true
	@State private var offset = ScrollOffset()
	@State private var nextTop: CGFloat = 0
	@State private var maximumOffset: CGFloat = 0

	private var nextOrder: Int { journey.calls.first?.stopOrder ?? 0 }
	/// Près du terminus, le prochain arrêt ne peut pas monter jusqu'en haut.
	private var hook: CGFloat { max(0, min(nextTop, maximumOffset)) }

	var body: some View {
		let past = journey.pastCalls(scheduled: scheduled)
		let calls = past + journey.calls
		let isPartial = isPartial(from: calls.first, past: past)
		let hook = hook
		ScrollViewReader { reader in
			ScrollView {
				VStack(spacing: 0) {
					TimelineView(.periodic(from: .now, by: 5)) { timeline in
						// Tous composés d'emblée : la liste s'ouvre au milieu, dont la hauteur doit être connue.
						VStack(spacing: 0) {
							ForEach(Array(calls.enumerated()), id: \.element.stopOrder) { index, call in
								let isPast = index < past.count
								CallRow(
									state: .init(
										call: call, isAdded: journey.isAdded, isCurrent: index == past.count, isLast: index == calls.count - 1,
										isPast: isPast, now: timeline.date),
									isFirst: index == 0, hasPrevious: index > 0 || isPartial, color: color,
									// Le temps restant avant un arrêt déjà desservi ne voudrait rien dire.
									format: isPast ? .absolute : model.settings.timeFormat, fade: .init(index: index, next: past.count))
									.background {
										if index == past.count {
											Color.clear.onGeometryChange(for: CGFloat.self) { $0.frame(in: .named(Self.space)).minY } action: { nextTop = $0 }
										}
									}
							}
						}
						.coordinateSpace(.named(Self.space))
						.animation(.smooth(duration: 0.6), value: nextOrder)
					}
					.padding(.bottom, 8)
					DataAttribution(networkIds: [journey.networkId])
				}
				.padding(.horizontal, 16)
			}
			.fadingTop()
			.scrollTargetBehavior(HookBehavior(hook: hook, offset: offset))
			.onScrollGeometryChange(for: CGFloat.self, of: \.contentOffset.y) { offset.y = $1 }
			.modifier(HookFeedback(hook: hook, isHooked: isHooked))
			.onScrollPhaseChange { _, phase, context in
				if phase == .interacting {
					isHooked = false
					offset.isDriven = true
				}
				if phase == .idle { offset.isDriven = false }
				// La liste se dit aussi au repos en apparaissant, avant d'avoir rejoint le prochain arrêt.
				if phase == .idle, !isHooked { isHooked = abs(context.geometry.contentOffset.y - hook) < 2 }
			}
			.onScrollGeometryChange(for: CGFloat.self) {
				$0.contentSize.height + $0.contentInsets.bottom - $0.containerSize.height
			} action: { _, offset in
				// La feuille change de hauteur, en s'ouvrant comme quand on la tire.
				maximumOffset = offset
				if isHooked { showNext(reader) }
			}
			.onChange(of: past.count) { before, _ in
				guard isHooked else { return }
				if before == 0 { showNext(reader) } else { withAnimation(.smooth(duration: 0.6)) { showNext(reader) } }
			}
			.onChange(of: model.sheet.isFollowing) { _, isFollowing in
				guard isFollowing else { return }
				isHooked = true
				withAnimation(.smooth(duration: 0.6)) { showNext(reader) }
			}
		}
		.task {
			guard let endpoint = journey.calls.first.flatMap({ journey.date?.scheduledCalls(from: $0.stopRef) }) else { return }
			// L'horaire théorique ne change pas : une réponse suffit.
			await retry(every: 30) {
				let found = await API.fetch(endpoint)
				if let found, !Task.isCancelled { scheduled = found.calls }
				return found
			}
		}
	}

	private static let space = "calls"

	/// Vrai si la liste commence après le terminus de départ : l'horaire théorique manque, ou la course, ajoutée, n'est connue
	/// que depuis qu'on la suit.
	private func isPartial(from first: Call?, past: [Call]) -> Bool {
		guard let first, past.isEmpty || journey.isAdded else { return false }
		return first.isBeyondOrigin(at: path?.distance(to: first))
	}

	private func showNext(_ reader: ScrollViewProxy) { reader.scrollTo(nextOrder, anchor: .top) }
}

/// Où en est la liste. Une classe que rien n'observe : la suivre ne redessine pas la vue à chaque image.
private final class ScrollOffset {
	var y: CGFloat = 0
	/// Le doigt, ou l'élan qu'il a donné, fait défiler la liste.
	var isDriven = false
}

/// Un défilement s'accroche au prochain arrêt s'il allait finir tout près, ou si son élan le dépassait de peu. Un franc
/// lancer passe outre, et l'on s'en éloigne librement.
private struct HookBehavior: ScrollTargetBehavior {
	let hook: CGFloat
	let offset: ScrollOffset

	func updateTarget(_ target: inout ScrollTarget, context _: TargetContext) {
		// SwiftUI l'applique aussi quand la feuille change de hauteur : près du terminus, la liste sauterait au prochain arrêt,
		// au-delà de sa fin, avant d'y revenir.
		guard offset.isDriven else { return }
		let overshoot = target.rect.minY - hook
		let crosses = (offset.y - hook) * overshoot < 0
		if abs(overshoot) < (crosses ? 240 : 40) { target.rect.origin.y = hook }
	}
}

/// Le cran se sent quand le doigt, ou l'élan qu'il a donné, amène le prochain arrêt à sa place.
private struct HookFeedback: ViewModifier {
	let hook: CGFloat
	let isHooked: Bool
	@State private var isOnHook = true

	func body(content: Content) -> some View {
		content
			.onScrollGeometryChange(for: Bool.self) { abs($0.contentOffset.y - hook) < 4 } action: { isOnHook = $1 }
			.sensoryFeedback(trigger: isOnHook) { _, isOnHook in isOnHook && !isHooked ? .impact(weight: .medium) : nil }
	}
}

extension View {
	/// Les arrêts s'effacent sous l'en-tête, qui n'a pas de fond pour les couvrir.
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

struct CallRow: View {
	let state: CallState
	let isFirst: Bool
	/// Un arrêt précède celui-ci, affiché ou déjà desservi.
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

import SwiftUI

struct CallsList: View {
	let journey: Journey
	let path: JourneyPath?
	let line: Line?
	@Binding var scheduled: JourneyCalls?
	@Environment(AppModel.self) private var model
	@State private var isHooked = true
	@State private var offset = ScrollOffset()
	@State private var nextTop: CGFloat = 0
	@State private var maximumOffset: CGFloat = 0

	private var nextOrder: Int { journey.calls.first?.stopOrder ?? 0 }
	private var hook: CGFloat { max(0, min(nextTop, maximumOffset)) }

	var body: some View {
		let past = journey.pastCalls(scheduled: scheduled?.calls ?? [])
		let calls = past + journey.calls
		let isPartial = isPartial(from: calls.first, past: past)
		let hook = hook
		ScrollViewReader { reader in
			ScrollView {
				CallRows(
					calls: calls, isAdded: journey.isAdded, passedCount: past.count, hasEarlierCalls: isPartial,
					line: line, networkIds: [journey.networkId]
				) { index in
					if index == past.count {
						Color.clear.onGeometryChange(for: CGFloat.self) { $0.frame(in: .named(Self.space)).minY } action: { nextTop = $0 }
					}
				}
				.coordinateSpace(.named(Self.space))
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
			await retry(every: 30) {
				let found = await API.fetch(endpoint)
				if let found, !Task.isCancelled { scheduled = found }
				return found
			}
		}
	}

	private static let space = "calls"

	private func isPartial(from first: Call?, past: [Call]) -> Bool {
		guard let first, past.isEmpty || journey.isAdded else { return false }
		return first.isBeyondOrigin(at: path?.distance(to: first))
	}

	private func showNext(_ reader: ScrollViewProxy) { reader.scrollTo(nextOrder, anchor: .top) }
}

/// Une classe que rien n'observe : la suivre ne redessine pas la vue à chaque image.
private final class ScrollOffset {
	var y: CGFloat = 0
	var isDriven = false
}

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

import SwiftUI

/// Desserte restante, le long d'un trait aux couleurs de la ligne.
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
							call: call, kind: journey.kind(of: call), isFirst: index == 0, hasPrevious: index > 0 || hasLeftOrigin,
							isLast: index == journey.calls.count - 1, isAdded: journey.isAdded,
							color: color, absolute: model.settings.absoluteTimes, now: timeline.date)
					}
					.buttonStyle(.plain)
				}
			}
			.animation(.smooth(duration: 0.6), value: journey.calls.first?.stopOrder)
		}
	}
}

private struct CallRow: View {
	let call: Call
	let kind: Journey.CallKind
	let isFirst: Bool
	/// Un arrêt précède celui-ci, affiché ou déjà desservi.
	let hasPrevious: Bool
	let isLast: Bool
	let isAdded: Bool
	let color: Color
	let absolute: Bool
	let now: Date

	/// À quai, c'est le départ qui compte : être arrivé avant son heure de départ n'est pas une avance.
	private var time: Call.Time { isDwelling ? call.departure : call.arrival ?? call.departure }

	private var isDwelling: Bool {
		guard isFirst, kind != .skipped, let arrival = call.arrival?.best.date else { return false }
		let departure = call.departure.best.date
		return arrival < departure && arrival <= now && now <= departure
	}

	private var label: String {
		if kind == .skipped, !absolute { return "Supprimé" }
		return time.best.label(absolute: absolute, now: now, imminent: "Imminent")
	}

	private var status: String? {
		if isDwelling { return "À quai" }
		return switch kind {
		case .skipped: "Arrêt non desservi"
		case .extra: "Desserte supplémentaire"
		case .regular: nil
		}
	}

	/// Minutes de retard, négatives en cas d'avance.
	private var delay: Int? {
		guard kind == .regular, !isAdded, let expected = time.expected else { return nil }
		let minutes = Int(expected.date.timeIntervalSince(time.aimed.date) / 60)
		return minutes == 0 ? nil : minutes
	}

	private var accent: Color {
		switch kind {
		case .skipped: .cancelled
		case .extra: .extraCall
		case .regular: isAdded || time.expected != nil ? .onTime : .primary
		}
	}

	var body: some View {
		HStack(spacing: 12) {
			ZStack {
				VStack(spacing: 0) {
					ZStack(alignment: .bottom) {
						Rectangle().fill(color).opacity(isFirst ? 0 : 1)
						// Le chemin déjà fait sort du fondu et s'étire jusqu'au prochain arrêt.
						Rectangle()
							.fill(LinearGradient(colors: [color.opacity(0), color], startPoint: .top, endPoint: .bottom))
							.padding(.top, -12)
							.scaleEffect(y: hasPrevious ? 1 : 0, anchor: .bottom)
							.opacity(isFirst ? 1 : 0)
					}
					.animation(.easeOut(duration: 0.8), value: hasPrevious)
					Rectangle().fill(isLast ? .clear : color)
				}
				.frame(width: 4)
				if kind == .skipped {
					Image(systemName: "xmark.circle.fill").foregroundStyle(.white, Color.cancelled).font(.system(size: 14))
				} else {
					Circle()
						.fill(kind == .extra ? Color.extraCall : Color(.systemBackground))
						.stroke(color, lineWidth: 3)
						.frame(width: isLast ? 14 : 11, height: isLast ? 14 : 11)
				}
			}
			.frame(width: 16)
			VStack(alignment: .leading, spacing: 1) {
				HStack(spacing: 5) {
					Text(call.stopName)
						.font(isLast ? .callout.bold() : .callout)
						.strikethrough(kind == .skipped)
						.foregroundStyle(kind == .skipped ? .secondary : .primary)
						.lineLimit(2)
					if let platform = call.platformName { PlatformBadge(code: platform) }
					if let flag { Image(systemName: flag.symbol).font(.caption).foregroundStyle(.secondary).accessibilityLabel(flag.label) }
				}
				if let status { Text(status).font(.caption).foregroundStyle(.secondary) }
			}
			.padding(.vertical, 7)
			Spacer(minLength: 4)
			VStack(alignment: .trailing, spacing: 0) {
				HStack(alignment: .top, spacing: 2) {
					if call.departure.expected != nil { RealtimeMark() }
					Text(label).font(.callout.bold().monospacedDigit()).strikethrough(kind == .skipped && absolute)
				}
				.foregroundStyle(accent)
				if let delay {
					Text(delay > 0 ? "+\(delay)'" : "-\(-delay)'")
						.font(.caption.weight(.semibold).monospacedDigit())
						.foregroundStyle(delay > 0 ? Color.doubtful : .cancelled)
						.accessibilityLabel(delay > 0 ? "Retard de \(delay) min" : "Avance de \(-delay) min")
				}
			}
			Image(systemName: "chevron.right").font(.caption2.bold()).foregroundStyle(.tertiary)
		}
		.frame(minHeight: 44)
		.contentShape(.rect)
		.accessibilityElement(children: .combine)
	}

	private var flag: (symbol: String, label: String)? {
		let flags = call.flags
		if !isLast, flags.contains("PHONE_PICKUP") { return ("phone.fill", "Montée sur réservation") }
		if !isLast, flags.contains("DRIVER_PICKUP") { return ("hand.raised.fill", "Montée sur signe au conducteur") }
		let (noPickup, noDropOff) = (flags.contains("NO_PICKUP"), flags.contains("NO_DROP_OFF"))
		if noDropOff, !noPickup { return ("arrow.up.right", "Montée uniquement") }
		if noPickup, !noDropOff { return ("arrow.down.right", "Descente uniquement") }
		return nil
	}
}

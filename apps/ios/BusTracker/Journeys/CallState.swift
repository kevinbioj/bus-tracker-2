import SwiftUI

struct CallState {
	let call: Call
	let isAdded: Bool
	/// Prochain arrêt de la course, ou celui où elle stationne.
	let isCurrent: Bool
	let isLast: Bool
	/// Arrêt où l'on monte : seule l'heure de départ y compte.
	var isBoarding = false
	/// Déjà desservi, ou en amont de l'arrêt où l'on monte : le vert annonce un passage à attendre, seules les ondes disent
	/// encore que l'heure est réelle.
	var isPast = false
	let now: Date

	var isEmphasized: Bool { isBoarding || isLast }
	var kind: CallKind { call.kind(isAdded: isAdded) }

	/// Le départ fait foi : arriver avant son heure de départ n'est pas une avance. Là où l'horaire prévoit un arrêt, c'est
	/// d'abord l'arrivée qu'on attend.
	private var time: Call.Time {
		guard !isBoarding, call.hasPlannedDwell, let arrival = call.arrival, now < arrival.best.date else { return call.departure }
		return arrival
	}

	private var isDwelling: Bool {
		guard isCurrent, kind != .skipped, let arrival = call.arrival?.best.date else { return false }
		let departure = call.departure.best.date
		return arrival < departure && arrival <= now && now <= departure
	}

	/// Temps d'arrêt prévu à l'horaire, tant que le véhicule n'est pas arrivé.
	private var upcomingDwell: String? {
		guard call.hasPlannedDwell, let arrival = call.arrival?.best.date, now < arrival else { return nil }
		return Self.minutes(from: arrival, to: call.departure.best.date).map { "Arrêt de \($0)" }
	}

	/// Rien en deçà d'une minute.
	private static func minutes(from start: Date, to end: Date) -> String? {
		let minutes = Int(end.timeIntervalSince(start) / 60)
		return minutes < 1 ? nil : minutes == 1 ? "1 minute" : "\(minutes) minutes"
	}

	fileprivate func isAbsolute(_ format: TimeFormat) -> Bool { format.isAbsolute(time.best.date, at: now) }

	fileprivate func label(_ format: TimeFormat) -> String {
		if kind == .skipped, !isAbsolute(format) { return "Supprimé" }
		return time.best.label(format, now: now, imminent: "Imminent")
	}

	var status: String? {
		if isDwelling {
			guard call.hasPlannedDwell else { return "À quai" }
			return "À quai, départ " + (Self.minutes(from: now, to: call.departure.best.date).map { "dans \($0)" } ?? "imminent")
		}
		return switch kind {
		case .skipped: "Arrêt non desservi"
		case .extra: "Desserte supplémentaire"
		case .regular: upcomingDwell
		}
	}

	/// Minutes de retard, négatives en cas d'avance.
	var delay: Int? {
		guard kind == .regular, !isAdded, let expected = time.expected else { return nil }
		let minutes = Int(expected.date.timeIntervalSince(time.aimed.date) / 60)
		return minutes == 0 ? nil : minutes
	}

	fileprivate var accent: Color {
		switch kind {
		case .skipped: .cancelled
		case .extra: .extraCall
		case .regular: !isPast && (isAdded || time.expected != nil) ? .onTime : .primary
		}
	}

	var flag: (symbol: String, label: String)? {
		if !isLast, let onDemand = call.onDemand { return (onDemand.symbol, onDemand.label) }
		if call.isPickupOnly { return ("arrow.up.right", "Montée uniquement") }
		if call.isDropOffOnly { return ("arrow.down.right", "Descente uniquement") }
		return nil
	}
}

struct CallTime: View {
	let state: CallState
	let format: TimeFormat

	var body: some View {
		TimeMark(
			text: state.label(format), isRealtime: state.call.departure.expected != nil,
			isStruck: state.kind == .skipped && state.isAbsolute(format))
			.foregroundStyle(state.accent)
	}
}

struct DelayMark: View {
	let minutes: Int

	var body: some View {
		Text(minutes > 0 ? "+\(minutes)'" : "-\(-minutes)'")
			.font(.achemine(.caption, bold: true))
			.foregroundStyle(minutes > 0 ? Color.doubtful : .cancelled)
			.accessibilityLabel(minutes > 0 ? "Retard de \(minutes) min" : "Avance de \(-minutes) min")
	}
}

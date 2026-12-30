import SwiftUI

struct CallState {
	let call: Call
	let lineType: VehicleType?
	let isAdded: Bool
	var isJourneyCanceled = false
	let isCurrent: Bool
	let isLast: Bool
	var isBoarding = false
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

	private var upcomingDwell: String? {
		guard call.hasPlannedDwell, let arrival = call.arrival?.best.date, now < arrival else { return nil }
		let minutes = Self.minutes(from: arrival, to: call.departure.best.date)
		return minutes < 1 ? nil : String(localized: "Arrêt de \(minutes) minutes")
	}

	private static func minutes(from start: Date, to end: Date) -> Int { Int(end.timeIntervalSince(start) / 60) }

	fileprivate func label(_ format: TimeFormat) -> String {
		if kind == .skipped { return time.aimed.localTime }
		let label = time.best.label(format, now: now)
		return label.isImminent ? String(localized: "Imminent") : label.text
	}

	private var dwellPlace: String {
		switch lineType {
		case .rail, .subway: String(localized: "À quai (train)", defaultValue: "À quai")
		case .ferry: String(localized: "À quai (bateau)", defaultValue: "À quai")
		case .tramway, .funicular: String(localized: "À quai")
		case .bus, .trolley, .coach, .gondola, .unknown, nil: String(localized: "À l'arrêt")
		}
	}

	var status: String? {
		if isDwelling {
			guard call.hasPlannedDwell else { return dwellPlace }
			let minutes = Self.minutes(from: now, to: call.departure.best.date)
			return minutes < 1 ? String(localized: "\(dwellPlace), départ imminent") : String(localized: "\(dwellPlace), départ dans \(minutes) minutes")
		}
		return switch kind {
		case .skipped: isJourneyCanceled ? nil : String(localized: "Arrêt non desservi")
		case .extra: String(localized: "Desserte supplémentaire")
		case .regular: upcomingDwell
		}
	}

	var delay: Int? {
		guard kind == .regular, !isAdded, let expected = time.expected else { return nil }
		let minutes = Int(expected.date.timeIntervalSince(time.aimed.date) / 60)
		return minutes == 0 ? nil : minutes
	}

	fileprivate var accent: Color {
		switch kind {
		case .skipped: .cancelled
		case .extra: .extraCall
		case .regular: isAdded || time.expected != nil ? .onTime : .primary
		}
	}

	var flag: (symbol: String, label: String)? {
		if !isLast, let onDemand = call.onDemand { return (onDemand.symbol, onDemand.label) }
		if call.isPickupOnly { return ("arrow.up.right", String(localized: "Montée uniquement")) }
		if call.isDropOffOnly { return ("arrow.down.right", String(localized: "Descente uniquement")) }
		return nil
	}
}

struct CallTime: View {
	let state: CallState
	let format: TimeFormat

	var body: some View {
		TimeMark(
			text: state.label(format), isRealtime: state.kind != .skipped && state.call.departure.expected != nil,
			isStruck: state.kind == .skipped)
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

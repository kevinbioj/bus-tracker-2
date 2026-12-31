import SwiftUI

extension FoldingChip {
	fileprivate static func fares(of journey: JourneyCalls?, line: Line?, boardingOrder: Int?, open: @escaping (JourneyFaresView) -> Void) -> [FoldingChip] {
		guard let journey, let fares = journey.fares, let range = fares.range(boardingAt: boardingOrder) else { return [] }
		return [
			.init(id: "fares", symbol: range.currency == "EUR" ? "eurosign" : "banknote", label: range.label, tone: .green, opticalOffset: -1) {
				open(.init(fares: fares, calls: journey.calls, isAdded: journey.isAdded, line: line))
			}
		]
	}

	fileprivate static func services(wheelchairAccessible: Bool?, bikesAllowed: Bool?, settings: Settings) -> [FoldingChip] {
		var lamps: [FoldingChip] = []
		if settings.showWheelchair {
			let label = wheelchairAccessible.map { $0 ? String(localized: "Accessible PMR") : String(localized: "Non accessible PMR") } ?? String(localized: "Accès PMR inconnu")
			lamps.append(.init(id: "wheelchair", symbol: Symbol.wheelchair, label: label, tone: .init(availability: wheelchairAccessible)))
		}
		if settings.showBikes {
			let label = bikesAllowed.map { $0 ? String(localized: "Vélos acceptés") : String(localized: "Vélos non acceptés") } ?? String(localized: "Vélos : inconnu")
			lamps.append(.init(id: "bikes", symbol: "bicycle", label: label, tone: .init(availability: bikesAllowed)))
		}
		return lamps
	}
}

struct VehicleLamps: View {
	let journey: Journey
	let scheduled: JourneyCalls?
	let alerts: [ServiceAlert]
	@Environment(AppModel.self) private var model
	@Environment(\.infoSheet) private var infoSheet

	var body: some View {
		JourneyChips(chips: lamps, alerts: alerts, networkIds: [journey.networkId]) { isCompact, reservesWidth in
			PositionLamp(journey: journey, format: model.settings.recordedTimeFormat, isCompact: isCompact, reservesWidth: reservesWidth) {
				infoSheet.wrappedValue = .positionHelp
			}
		}
	}

	private var lamps: [FoldingChip] {
		var lamps = FoldingChip.fares(of: scheduled, line: model.catalog.line(journey.lineId), boardingOrder: nil) { view in infoSheet.wrappedValue = .init { view } }
		switch journey.vehicle?.airConditioning {
		case .present: lamps.append(.init(id: "air", symbol: "snowflake", label: String(localized: "Climatisé"), tone: .sky))
		case .outOfService: lamps.append(.init(id: "air", symbol: "snowflake.slash", label: String(localized: "Climatisation hors-service"), tone: .orange))
		case .absent: lamps.append(.init(id: "air", symbol: "snowflake.slash", label: String(localized: "Climatisation absente"), tone: .neutral))
		case nil: break
		}
		switch journey.occupancy {
		case .low: lamps.append(.init(id: "occupancy", symbol: "person.fill", label: String(localized: "Faible affluence"), tone: .green))
		case .medium: lamps.append(.init(id: "occupancy", symbol: "person.2.fill", label: String(localized: "Affluence moyenne"), tone: .orange))
		case .high: lamps.append(.init(id: "occupancy", symbol: "person.3.fill", label: String(localized: "Forte affluence"), tone: .red))
		case .noPassengers: lamps.append(.init(id: "occupancy", symbol: "nosign", label: String(localized: "Ne prend pas de voyageur"), tone: .red))
		case nil: break
		}
		return lamps + FoldingChip.services(wheelchairAccessible: journey.wheelchairAccessible, bikesAllowed: journey.bikesAllowed, settings: model.settings)
	}
}

struct ScheduledLamps: View {
	let departure: Departure
	let scheduled: JourneyCalls?
	let alerts: [ServiceAlert]
	let networkIds: [Int]
	@Environment(AppModel.self) private var model
	@Environment(\.infoSheet) private var infoSheet

	var body: some View {
		let boardingOrder = scheduled.flatMap { departure.order(in: $0.calls) }
		let fares = FoldingChip.fares(of: scheduled, line: model.catalog.line(departure.lineId), boardingOrder: boardingOrder) { view in infoSheet.wrappedValue = .init { view } }
		let lamps = fares + FoldingChip.services(wheelchairAccessible: departure.wheelchairAccessible, bikesAllowed: departure.bikesAllowed, settings: model.settings)
		if model.hasInfo(lamps, alerts: alerts, networkIds: networkIds) {
			JourneyChips(chips: lamps, alerts: alerts, networkIds: networkIds) { _, _ in EmptyView() }
		}
	}
}

private struct JourneyChips<Position: View>: View {
	let chips: [FoldingChip]
	let alerts: [ServiceAlert]
	let networkIds: [Int]
	@ViewBuilder let position: (_ isCompact: Bool, _ reservesWidth: Bool) -> Position

	var body: some View {
		InfoChips(chips: chips, alertsTitle: "Perturbations sur la course", alerts: alerts, networkIds: networkIds, leading: position) { _ in EmptyView() }
			.frame(height: 30)
	}
}

private struct PositionLamp: View {
	let journey: Journey
	let format: TimeFormat
	let isCompact: Bool
	let reservesWidth: Bool
	let action: () -> Void

	var body: some View {
		let kind = journey.positionKind
		TimelineView(.periodic(from: .now, by: 1)) { timeline in
			let isAbsolute = format.isAbsolute(journey.position.recordedAt.date, at: timeline.date)
			let age = age(at: timeline.date, isAbsolute: isAbsolute)
			Button(action: action) {
				HStack(spacing: 5) {
					Image(systemName: PositionKind.symbol)
						.font(.system(size: 12, weight: .semibold))
						.symbolEffect(.bounce, value: journey.position.recordedAt)
					if !isCompact {
						Text(kind.label).font(.achemine(.footnote, bold: true))
						Text(reservesWidth ? isAbsolute ? "00:00:00" : "00 min" : age).font(.achemine(.footnote)).opacity(0.85).contentTransition(.numericText())
					}
				}
				.lineLimit(1)
				.fixedSize()
				.chip(kind.tone, isStretched: !isCompact)
			}
			.buttonStyle(.plain)
			.accessibilityLabel(isAbsolute ? "\(kind.title), relevée à \(age)" : "\(kind.title), relevée il y a \(age)")
		}
	}

	private func age(at now: Date, isAbsolute: Bool) -> String {
		let date = journey.position.recordedAt.date
		if isAbsolute { return date.formatted(Date.preciseTimePattern) }
		let seconds = max(0, Int(now.timeIntervalSince(date)))
		return seconds < 60 ? "\(seconds) s" : seconds < 3600 ? "\(seconds / 60) min" : "\(seconds / 3600) h"
	}
}

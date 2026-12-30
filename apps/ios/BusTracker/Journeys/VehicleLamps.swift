import SwiftUI

private struct Lamp: Identifiable {
	let id: String
	let symbol: String
	let label: String
	let tone: Chip.Tone
	var opticalOffset: CGFloat = 0
	var open: (() -> Void)?

	static func fares(of journey: JourneyCalls?, line: Line?, boardingOrder: Int? = nil, open: @escaping (JourneyFaresView) -> Void) -> [Lamp] {
		guard let journey, let fares = journey.fares, let range = fares.range(boardingAt: boardingOrder) else { return [] }
		return [
			.init(id: "fares", symbol: range.currency == "EUR" ? "eurosign" : "banknote", label: range.label, tone: .green, opticalOffset: -1) {
				open(.init(fares: fares, calls: journey.calls, line: line))
			}
		]
	}

	static func services(wheelchairAccessible: Bool?, bikesAllowed: Bool?, settings: Settings) -> [Lamp] {
		var lamps: [Lamp] = []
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
	@State private var expanded: String?

	var body: some View {
		HStack(spacing: 6) {
			PositionLamp(journey: journey, format: model.settings.recordedTimeFormat, isCompact: expanded != nil) {
				infoSheet.wrappedValue = .positionHelp
			}
			LampButtons(lamps: lamps, expanded: $expanded)
			InfoLamps(alerts: alerts, networkIds: [journey.networkId])
		}
		.lampRow(expanded: $expanded)
		.loadingNotes(of: [journey.networkId])
	}

	private var lamps: [Lamp] {
		var lamps = Lamp.fares(of: scheduled, line: model.catalog.line(journey.lineId)) { view in infoSheet.wrappedValue = .init { view } }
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
		return lamps + Lamp.services(wheelchairAccessible: journey.wheelchairAccessible, bikesAllowed: journey.bikesAllowed, settings: model.settings)
	}
}

struct ScheduledLamps: View {
	let departure: Departure
	let scheduled: JourneyCalls?
	let alerts: [ServiceAlert]
	let networkIds: [Int]
	@Environment(AppModel.self) private var model
	@Environment(\.infoSheet) private var infoSheet
	@State private var expanded: String?

	var body: some View {
		let boardingOrder = scheduled.flatMap { departure.order(in: $0.calls) }
		let fares = Lamp.fares(of: scheduled, line: model.catalog.line(departure.lineId), boardingOrder: boardingOrder) { view in infoSheet.wrappedValue = .init { view } }
		let lamps = fares + Lamp.services(wheelchairAccessible: departure.wheelchairAccessible, bikesAllowed: departure.bikesAllowed, settings: model.settings)
		if !lamps.isEmpty || !alerts.isEmpty || !model.catalog.annotated(networkIds).isEmpty {
			HStack(spacing: 6) {
				LampButtons(lamps: lamps, expanded: $expanded)
				InfoLamps(alerts: alerts, networkIds: networkIds)
			}
			.lampRow(expanded: $expanded)
		}
	}
}

private struct InfoLamps: View {
	let alerts: [ServiceAlert]
	let networkIds: [Int]

	var body: some View {
		AlertsButton(title: "Perturbations sur la course", alerts: alerts) {
			HStack(spacing: 3) {
				Image(systemName: ServiceAlert.symbol).font(.system(size: 12, weight: .semibold))
				if alerts.count > 1 { Text("\(alerts.count)").font(.achemine(.footnote, bold: true)) }
			}
			.lamp(.amber, isStretched: alerts.count > 1, padding: 8)
		}
		NotesButton(networkIds: networkIds) {
			Image(systemName: "info").font(.system(size: 13, weight: .bold)).lamp(.branding, isStretched: false)
		}
	}
}

private struct LampButtons: View {
	let lamps: [Lamp]
	@Binding var expanded: String?

	var body: some View {
		ForEach(lamps) { lamp in
			Button {
				if expanded == lamp.id, let open = lamp.open { open() }
				expanded = expanded == lamp.id ? nil : lamp.id
			} label: {
				label(lamp)
			}
				.buttonStyle(.plain)
				.accessibilityLabel(lamp.label)
		}
	}

	private func label(_ lamp: Lamp) -> some View {
		HStack(spacing: 5) {
			Image(systemName: lamp.symbol).font(.system(size: 13, weight: .semibold)).offset(x: lamp.opticalOffset)
			if expanded == lamp.id {
				Text(lamp.label).font(.achemine(.footnote, bold: true)).lineLimit(1).minimumScaleFactor(0.8).transition(.opacity)
				if lamp.open != nil { Image(systemName: "chevron.right").font(.caption2.bold()).opacity(0.7).transition(.opacity) }
			}
		}
		.lamp(lamp.tone, isStretched: expanded == lamp.id)
	}
}

private struct PositionLamp: View {
	let journey: Journey
	let format: TimeFormat
	let isCompact: Bool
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
						Text(age).font(.achemine(.footnote)).opacity(0.85).contentTransition(.numericText())
					}
				}
				.lineLimit(1)
				.fixedSize()
				.lamp(kind.tone, isStretched: !isCompact)
			}
			.buttonStyle(.plain)
			.accessibilityLabel(isAbsolute ? "\(kind.title), relevée à \(age)" : "\(kind.title), relevée il y a \(age)")
		}
	}

	private func age(at now: Date, isAbsolute: Bool) -> String {
		let date = journey.position.recordedAt.date
		if isAbsolute { return date.formatted("HH:mm:ss") }
		let seconds = max(0, Int(now.timeIntervalSince(date)))
		return seconds < 60 ? "\(seconds) s" : seconds < 3600 ? "\(seconds / 60) min" : "\(seconds / 3600) h"
	}
}

extension View {
	fileprivate func lampRow(expanded: Binding<String?>) -> some View {
		frame(maxWidth: .infinity, minHeight: 30, maxHeight: 30, alignment: .leading)
			.animation(.snappy(duration: 0.28), value: expanded.wrappedValue)
			.sensoryFeedback(.selection, trigger: expanded.wrappedValue)
			.task(id: expanded.wrappedValue) {
				guard expanded.wrappedValue != nil else { return }
				try? await Task.sleep(for: .seconds(3))
				if !Task.isCancelled { expanded.wrappedValue = nil }
			}
	}

	fileprivate func lamp(_ tone: Chip.Tone, isStretched: Bool, padding: CGFloat = 10) -> some View {
		self.padding(.horizontal, isStretched ? padding : 0)
			.frame(minWidth: 28, minHeight: 28)
			.foregroundStyle(tone.foreground)
			.background(tone.background, in: .capsule)
	}
}

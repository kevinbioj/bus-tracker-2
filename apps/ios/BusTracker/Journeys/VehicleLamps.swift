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

	var body: some View {
		LampRow(lamps: lamps, alerts: alerts, networkIds: [journey.networkId]) { isCompact, reservesWidth in
			PositionLamp(journey: journey, format: model.settings.recordedTimeFormat, isCompact: isCompact, reservesWidth: reservesWidth) {
				infoSheet.wrappedValue = .positionHelp
			}
		}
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

	var body: some View {
		let boardingOrder = scheduled.flatMap { departure.order(in: $0.calls) }
		let fares = Lamp.fares(of: scheduled, line: model.catalog.line(departure.lineId), boardingOrder: boardingOrder) { view in infoSheet.wrappedValue = .init { view } }
		let lamps = fares + Lamp.services(wheelchairAccessible: departure.wheelchairAccessible, bikesAllowed: departure.bikesAllowed, settings: model.settings)
		if !lamps.isEmpty || !alerts.isEmpty || !model.catalog.annotated(networkIds).isEmpty {
			LampRow(lamps: lamps, alerts: alerts, networkIds: networkIds) { _, _ in EmptyView() }
		}
	}
}

private struct LampRow<Position: View>: View {
	private static var notesId: String { "notes" }

	let lamps: [Lamp]
	let alerts: [ServiceAlert]
	let networkIds: [Int]
	@ViewBuilder let position: (_ isCompact: Bool, _ reservesWidth: Bool) -> Position
	@Environment(AppModel.self) private var model
	@State private var expanded: String?
	@State private var availableWidth: CGFloat = 0
	@State private var foldedWidth: CGFloat = 0
	@State private var widths: [String: CGFloat] = [:]

	private var hasNotes: Bool { !model.catalog.annotated(networkIds).isEmpty }

	private var unfolded: Set<String> {
		if let expanded { return [expanded] }
		guard availableWidth > 0, foldedWidth > 0 else { return [] }
		var free = availableWidth - foldedWidth
		var unfolded: Set<String> = []
		for id in lamps.map(\.id) + (hasNotes ? [Self.notesId] : []) {
			guard let width = widths[id], width - Chip.minimumSize <= free else { continue }
			free -= width - Chip.minimumSize
			unfolded.insert(id)
		}
		return unfolded
	}

	var body: some View {
		row(unfolded, isCompact: expanded != nil, reservesWidth: false)
			.frame(minWidth: 0, maxWidth: .infinity, minHeight: 30, maxHeight: 30, alignment: .leading)
			.background(alignment: .leading) { measures.hidden() }
			.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in resize { availableWidth = width } }
			.folding($expanded)
	}

	private var measures: some View {
		ZStack {
			row([], isCompact: false, reservesWidth: true).fixedSize()
				.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in resize { foldedWidth = width } }
			ForEach(lamps) { lamp in
				label(lamp, isUnfolded: true).fixedSize()
					.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in resize { widths[lamp.id] = width } }
			}
			if hasNotes {
				NotesButton(networkIds: networkIds).fixedSize()
					.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in resize { widths[Self.notesId] = width } }
			}
		}
	}

	private func resize(_ update: () -> Void) {
		withAnimation(availableWidth == 0 ? nil : .folding, update)
	}

	private func row(_ unfolded: Set<String>, isCompact: Bool, reservesWidth: Bool) -> some View {
		HStack(spacing: 6) {
			position(isCompact, reservesWidth)
			ForEach(lamps) { lamp in
				let isUnfolded = unfolded.contains(lamp.id)
				Button { touch(lamp, isUnfolded: isUnfolded) } label: { label(lamp, isUnfolded: isUnfolded) }
					.buttonStyle(.plain)
					.accessibilityLabel(lamp.label)
			}
			AlertsButton(title: "Perturbations sur la course", alerts: alerts)
			NotesButton(networkIds: networkIds, isFolded: !unfolded.contains(Self.notesId))
		}
	}

	private func touch(_ lamp: Lamp, isUnfolded: Bool) {
		if isUnfolded {
			lamp.open?()
			expanded = nil
		} else {
			expanded = lamp.id
		}
	}

	private func label(_ lamp: Lamp, isUnfolded: Bool) -> some View {
		HStack(spacing: 5) {
			Image(systemName: lamp.symbol).font(.system(size: 13, weight: .semibold)).offset(x: lamp.opticalOffset)
			if isUnfolded {
				Text(lamp.label).font(.achemine(.footnote, bold: true)).lineLimit(1).minimumScaleFactor(0.8).transition(.opacity)
				if lamp.open != nil { Image(systemName: "chevron.right").font(.caption2.bold()).opacity(0.7).transition(.opacity) }
			}
		}
		.chip(lamp.tone, isStretched: isUnfolded)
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
		if isAbsolute { return date.formatted("HH:mm:ss") }
		let seconds = max(0, Int(now.timeIntervalSince(date)))
		return seconds < 60 ? "\(seconds) s" : seconds < 3600 ? "\(seconds / 60) min" : "\(seconds / 3600) h"
	}
}

extension Animation {
	static let folding = Animation.snappy(duration: 0.28)
}

extension View {
	func folding(_ expanded: Binding<String?>) -> some View {
		animation(.folding, value: expanded.wrappedValue)
			.sensoryFeedback(.selection, trigger: expanded.wrappedValue)
			.task(id: expanded.wrappedValue) {
				guard expanded.wrappedValue != nil else { return }
				try? await Task.sleep(for: .seconds(3))
				if !Task.isCancelled { withAnimation(.folding) { expanded.wrappedValue = nil } }
			}
	}
}

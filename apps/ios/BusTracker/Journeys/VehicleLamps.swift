import SwiftUI

struct VehicleLamps: View {
	private struct Lamp: Identifiable {
		let id: String
		let symbol: String
		let label: String
		let tone: Chip.Tone
	}

	let journey: Journey
	let alerts: [ServiceAlert]
	@Environment(AppModel.self) private var model
	@Environment(\.infoSheet) private var infoSheet
	@State private var expanded: String?

	var body: some View {
		HStack(spacing: 6) {
			PositionLamp(journey: journey, format: model.settings.recordedTimeFormat, isCompact: expanded != nil) {
				infoSheet.wrappedValue = .positionHelp
			}
			ForEach(lamps) { lamp in
				Button { expanded = expanded == lamp.id ? nil : lamp.id } label: { view(lamp) }
					.buttonStyle(.plain)
					.accessibilityLabel(lamp.label)
			}
			AlertsButton(title: "Perturbations sur la course", alerts: alerts) {
				HStack(spacing: 3) {
					Image(systemName: ServiceAlert.symbol).font(.system(size: 12, weight: .semibold))
					if alerts.count > 1 { Text("\(alerts.count)").font(.achemine(.footnote, bold: true)) }
				}
				.lamp(.amber, isStretched: alerts.count > 1, padding: 8)
			}
			NotesButton(networkIds: [journey.networkId]) {
				Image(systemName: "info").font(.system(size: 13, weight: .bold)).lamp(.branding, isStretched: false)
			}
		}
		.frame(maxWidth: .infinity, minHeight: 30, maxHeight: 30, alignment: .leading)
		.loadingNotes(of: [journey.networkId])
		.animation(.snappy(duration: 0.28), value: expanded)
		.sensoryFeedback(.selection, trigger: expanded)
		.task(id: expanded) {
			guard expanded != nil else { return }
			try? await Task.sleep(for: .seconds(3))
			if !Task.isCancelled { expanded = nil }
		}
	}

	private func view(_ lamp: Lamp) -> some View {
		HStack(spacing: 5) {
			Image(systemName: lamp.symbol).font(.system(size: 13, weight: .semibold))
			if expanded == lamp.id {
				Text(lamp.label).font(.achemine(.footnote, bold: true)).lineLimit(1).minimumScaleFactor(0.8).transition(.opacity)
			}
		}
		.lamp(lamp.tone, isStretched: expanded == lamp.id)
	}

	private var lamps: [Lamp] {
		var lamps: [Lamp] = []
		switch journey.vehicle?.airConditioning {
		case .present: lamps.append(.init(id: "air", symbol: "snowflake", label: "Climatisé", tone: .sky))
		case .outOfService: lamps.append(.init(id: "air", symbol: "snowflake.slash", label: "Climatisation hors-service", tone: .orange))
		case .absent: lamps.append(.init(id: "air", symbol: "snowflake.slash", label: "Climatisation absente", tone: .neutral))
		case nil: break
		}
		switch journey.occupancy {
		case .low: lamps.append(.init(id: "occupancy", symbol: "person.fill", label: "Faible affluence", tone: .green))
		case .medium: lamps.append(.init(id: "occupancy", symbol: "person.2.fill", label: "Affluence moyenne", tone: .orange))
		case .high: lamps.append(.init(id: "occupancy", symbol: "person.3.fill", label: "Forte affluence", tone: .red))
		case .noPassengers: lamps.append(.init(id: "occupancy", symbol: "nosign", label: "Ne prend pas de voyageur", tone: .red))
		case nil: break
		}
		if model.settings.showWheelchair {
			let label = journey.wheelchairAccessible.map { $0 ? "Accessible PMR" : "Non accessible PMR" } ?? "Accès PMR inconnu"
			lamps.append(.init(id: "wheelchair", symbol: Symbol.wheelchair, label: label, tone: .init(availability: journey.wheelchairAccessible)))
		}
		if model.settings.showBikes {
			let label = journey.bikesAllowed.map { $0 ? "Vélos acceptés" : "Vélos non acceptés" } ?? "Vélos : inconnu"
			lamps.append(.init(id: "bikes", symbol: "bicycle", label: label, tone: .init(availability: journey.bikesAllowed)))
		}
		return lamps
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
			.accessibilityLabel("Position \(kind.label), relevée \(isAbsolute ? "à" : "il y a") \(age)")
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
	fileprivate func lamp(_ tone: Chip.Tone, isStretched: Bool, padding: CGFloat = 10) -> some View {
		self.padding(.horizontal, isStretched ? padding : 0)
			.frame(minWidth: 28, minHeight: 28)
			.foregroundStyle(tone.foreground)
			.background(tone.background, in: .capsule)
	}
}

import SwiftUI

struct DepartureRows: View {
	let departures: [Departure]
	var isArrivals = false
	var onPlatform = false
	@Environment(AppModel.self) private var model

	var body: some View {
		// Sans sa ligne, un passage n'aurait qu'un « ? » pour pictogramme.
		let rows = departures.enumerated().filter { model.catalog.line($0.element.lineId) != nil }
		ForEach(Array(rows), id: \.offset) { _, departure in
			if let journeyId = departure.trackedJourneyId {
				Button { model.push(.journey(journeyId)) } label: { row(departure) }.buttonStyle(.plain)
			} else {
				row(departure)
			}
		}
		.listRowInsets(.init(top: 4, leading: 16, bottom: 4, trailing: 16))
		.listRowBackground(Color.clear)
	}

	private func row(_ departure: Departure) -> some View {
		DepartureRow(
			departure: departure, line: model.catalog.line(departure.lineId), isArrivals: isArrivals, onPlatform: onPlatform, settings: model.settings)
	}
}

private struct DepartureRow: View {
	let departure: Departure
	let line: Line?
	let isArrivals: Bool
	let onPlatform: Bool
	let settings: Settings

	private var isTracked: Bool { departure.trackedJourneyId != nil }
	private var isSkipped: Bool { departure.callStatus == .skipped }
	private var isDoubtful: Bool { !isSkipped && departure.potentiallyCanceled }
	private var isRealtime: Bool { departure.expectedTime != nil || (isSkipped && departure.realtime) }

	private var accent: Color {
		if isSkipped { return .cancelled }
		if isDoubtful { return .doubtful }
		if departure.callStatus == .unscheduled { return .extraCall }
		return isRealtime ? .onTime : .primary
	}

	var body: some View {
		let time = departure.expectedTime ?? departure.aimedTime
		HStack(spacing: 10) {
			LineBadge(line: line, height: 30, maxWidth: 76)
			VStack(alignment: .leading, spacing: 2) {
				if let code = departure.missionCode { Text(code).font(.caption2.monospaced().bold()).foregroundStyle(.secondary) }
				HStack(spacing: 4) {
					Text((isArrivals ? departure.originName : nil) ?? departure.destination ?? departure.stopName)
						.font(.achemine(.subheadline))
						.lineLimit(2)
					if departure.onDemand == "PHONE" { Image(systemName: "phone.fill").font(.caption2).foregroundStyle(.secondary) }
					if departure.onDemand == "DRIVER" { Image(systemName: "hand.raised.fill").font(.caption2).foregroundStyle(.secondary) }
					if settings.showWheelchair, let accessible = departure.wheelchairAccessible {
						Image(systemName: "figure.roll").font(.caption2).foregroundStyle(accessible ? Color.blue : .cancelled)
					}
				}
				if let subtitle { Text(subtitle).font(.achemine(.caption)).foregroundStyle(.secondary).lineLimit(1) }
			}
			Spacer(minLength: 4)
			if let platform = departure.platformName { PlatformBadge(code: platform) }
			VStack(alignment: .trailing, spacing: 1) {
				TimelineView(.periodic(from: .now, by: 5)) { timeline in
					HStack(alignment: .top, spacing: 2) {
						if isRealtime { RealtimeMark() }
						Text(time.label(absolute: settings.absoluteTimes, now: timeline.date, imminent: "< 1 min"))
							.font(.achemine(.subheadline, bold: true)).strikethrough(isSkipped)
					}
				}
				if let note { Text(note).font(.achemine(.caption2, bold: true)) }
				else if let aimedTime { Text(aimedTime).font(.achemine(.caption2)).strikethrough().foregroundStyle(.secondary) }
			}
			.foregroundStyle(accent)
			Image(systemName: "location.magnifyingglass").font(.caption).foregroundStyle(.tertiary).opacity(isTracked ? 1 : 0)
		}
		.frame(minHeight: 44)
		.contentShape(.rect)
		.accessibilityElement(children: .combine)
		.accessibilityHint(isTracked ? "Localise le véhicule sur la carte" : "")
	}

	private var note: String? {
		if isSkipped { return departure.canceled ? "Course supprimée" : "Arrêt non desservi" }
		if isDoubtful { return "Potentiellement supprimée" }
		if departure.temporary { return departure.relocated && !onPlatform ? "Arrêt déplacé" : "Arrêt provisoire" }
		return nil
	}

	private var aimedTime: String? {
		guard let expected = departure.expectedTime else { return nil }
		let aimed = departure.aimedTime.localTime
		return aimed == expected.localTime ? nil : aimed
	}

	private var subtitle: String? {
		let distance = departure.distance.map { $0 >= 1000 ? String(format: "%.1f km", $0 / 1000) : "\(Int(($0 / 10).rounded() * 10)) m" }
		let parts = [
			departure.stopAreaName, distance, departure.journeyNumber,
			settings.showVehicleNumber ? departure.vehicleNumber.map { "n°\($0)" } : nil,
			settings.showVoitureNumber ? departure.voitureNumber : nil,
		].compactMap { $0 }
		return parts.isEmpty ? nil : parts.joined(separator: " · ")
	}
}

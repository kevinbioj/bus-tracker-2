import SwiftUI

struct DepartureRows: View {
	let departures: [Departure]
	/// Station ou quai du tableau ; sans lui, chaque départ vient de sa propre station.
	var stopRef: String?
	var isArrivals = false
	var onPlatform = false
	@Environment(AppModel.self) private var model

	var body: some View {
		// Sans sa ligne, un passage n'aurait qu'un « ? » pour pictogramme.
		let rows = departures.enumerated().filter { model.catalog.line($0.element.lineId) != nil }
		ForEach(Array(rows), id: \.offset) { _, departure in
			if let route = route(to: departure) {
				Button { model.push(route) } label: { row(departure) }.buttonStyle(.plain)
			} else {
				row(departure)
			}
		}
		.listRowInsets(.init(top: 4, leading: 16, bottom: 4, trailing: 16))
		.listRowBackground(Color.clear)
	}

	/// Le véhicule qui assure la course, à défaut sa desserte.
	private func route(to departure: Departure) -> Route? {
		if let journeyId = departure.trackedJourneyId { return .journey(journeyId) }
		guard departure.journeyRef != nil, departure.serviceDate != nil else { return nil }
		return .scheduledJourney(.init(stopRef: stopRef ?? departure.stopAreaRef ?? departure.stopRef, departure: departure))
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

	var body: some View {
		HStack(spacing: 10) {
			LineBadge(line: line, height: 30, maxWidth: 76)
			VStack(alignment: .leading, spacing: 2) {
				if let code = departure.missionCode { Text(code).font(.caption2.monospaced().bold()).foregroundStyle(.secondary) }
				HStack(spacing: 4) {
					Text((isArrivals ? departure.originName : nil) ?? departure.destination ?? departure.stopName)
						.font(.achemine(.subheadline))
						.lineLimit(2)
					if let onDemand = departure.onDemand { Image(systemName: onDemand.symbol).font(.caption2).foregroundStyle(.secondary) }
					if settings.showWheelchair, let accessible = departure.wheelchairAccessible {
						Image(systemName: Symbol.wheelchair).font(.caption2).foregroundStyle(accessible ? Color.blue : .cancelled)
					}
				}
				if let subtitle { Text(subtitle).font(.achemine(.caption)).foregroundStyle(.secondary).lineLimit(1) }
			}
			Spacer(minLength: 4)
			if let platform = departure.platformName { PlatformBadge(code: platform) }
			VStack(alignment: .trailing, spacing: 1) {
				TimelineView(.periodic(from: .now, by: 5)) { timeline in
					HStack(alignment: .top, spacing: 2) {
						if departure.isRealtime { RealtimeMark() }
						Text(departure.time.label(settings.timeFormat, now: timeline.date, imminent: "< 1 min"))
							.font(.achemine(.subheadline, bold: true)).strikethrough(departure.isSkipped)
					}
				}
				if let note = departure.note(onPlatform: onPlatform) { Text(note).font(.achemine(.caption2, bold: true)) }
				else if let aimedTime { Text(aimedTime).font(.achemine(.caption2)).strikethrough().foregroundStyle(.secondary) }
			}
			.foregroundStyle(departure.accent)
			Image(systemName: isTracked ? Symbol.locate : "chevron.right").font(.caption).foregroundStyle(.tertiary)
				.frame(width: 16)
				.opacity(isTracked || departure.journeyRef != nil ? 1 : 0)
		}
		.frame(minHeight: 44)
		.contentShape(.rect)
		.accessibilityElement(children: .combine)
		.accessibilityHint(isTracked ? "Localise le véhicule sur la carte" : departure.journeyRef != nil ? "Affiche la desserte" : "")
	}

	private var aimedTime: String? {
		guard let expected = departure.expectedTime else { return nil }
		let aimed = departure.aimedTime.localTime
		return aimed == expected.localTime ? nil : aimed
	}

	private var subtitle: String? {
		let parts = [
			departure.stopAreaName, departure.distanceLabel, departure.journeyNumber,
			settings.showVehicleNumber ? departure.vehicleNumber.map { "n°\($0)" } : nil,
			settings.showVoitureNumber ? departure.voitureNumber : nil,
		].compactMap { $0 }
		return parts.isEmpty ? nil : parts.joined(separator: " · ")
	}
}

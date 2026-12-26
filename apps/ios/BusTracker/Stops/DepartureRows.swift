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
			let route = route(to: departure)
			let row = DepartureRow(
				departure: departure, line: model.catalog.line(departure.lineId), route: route, isArrivals: isArrivals, onPlatform: onPlatform,
				settings: model.settings)
			if let route { Button { model.push(route) } label: { row }.buttonStyle(.plain) } else { row }
		}
		.listRowInsets(.init(top: 4, leading: 16, bottom: 4, trailing: 16))
		.listRowBackground(Color.clear)
	}

	private func route(to departure: Departure) -> Route? {
		if let journeyId = departure.trackedJourneyId { return .journey(journeyId) }
		let origin = stopRef ?? departure.stopAreaRef ?? departure.stopRef
		return departure.scheduledCalls(from: origin).map { _ in .scheduledJourney(.init(stopRef: origin, departure: departure)) }
	}
}

private struct DepartureRow: View {
	let departure: Departure
	let line: Line?
	let route: Route?
	let isArrivals: Bool
	let onPlatform: Bool
	let settings: Settings

	private var isTracked: Bool { departure.trackedJourneyId != nil }

	var body: some View {
		HStack(spacing: 10) {
			LineBadge(line: line, height: 30, maxWidth: 76)
			VStack(alignment: .leading, spacing: 2) {
				if let code = departure.missionCode { MissionCode(code: code) }
				HStack(spacing: 4) {
					Text((isArrivals ? departure.originName : nil) ?? departure.headsign)
						.font(.achemine(.subheadline))
						.lineLimit(2)
					if let onDemand = departure.onDemand { OnDemandMark(onDemand: onDemand) }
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
					TimeMark(
						text: departure.timeLabel(settings.timeFormat, now: timeline.date), isRealtime: departure.isRealtime,
						isStruck: departure.isSkipped)
						.font(.achemine(.subheadline, bold: true))
				}
				if let note = departure.note(onPlatform: onPlatform) { Text(note).font(.achemine(.caption2, bold: true)) }
				else if let aimedTime { Text(aimedTime).font(.achemine(.caption2)).strikethrough().foregroundStyle(.secondary) }
			}
			.foregroundStyle(departure.accent)
			Image(systemName: isTracked ? Symbol.locate : "chevron.right").font(.caption).foregroundStyle(.tertiary)
				.frame(width: 16)
				.opacity(route == nil ? 0 : 1)
		}
		.frame(minHeight: 44)
		.contentShape(.rect)
		.accessibilityElement(children: .combine)
		.accessibilityHint(isTracked ? "Localise le véhicule sur la carte" : route != nil ? "Affiche la desserte" : "")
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

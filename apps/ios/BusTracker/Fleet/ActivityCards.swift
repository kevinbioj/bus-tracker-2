import SwiftUI

struct LineActivityCard: View {
	let activity: LineActivity
	let timeZone: TimeZone
	@Environment(AppModel.self) private var model

	var body: some View {
		let line = model.catalog.line(activity.lineId)
		ColoredCard(line: line, size: .compact(minHeight: 38)) {
			HStack(spacing: 12) {
				LineBadge(line: line, height: 28, maxWidth: 70).frame(minWidth: 44)
				HStack(spacing: 8) {
					if activity.isOngoing {
						Text("depuis").font(.achemine(.body))
						Text(activity.startedAt.time(in: timeZone))
					} else {
						Text(activity.startedAt.time(in: timeZone))
						Image(systemName: "arrow.right").font(.callout)
						Text(activity.updatedAt.time(in: timeZone))
					}
				}
				.font(.achemine(.body, bold: true))
			}
		}
		.linked(to: .line(activity.lineId))
	}
}

struct JourneyActivityCard: View {
	let journey: JourneyActivity
	let timeZone: TimeZone
	let hasDetails: Bool
	@Environment(AppModel.self) private var model

	var body: some View {
		let line = model.catalog.line(journey.lineId)
		ColoredCard(line: line, size: .compact(minHeight: 54)) {
			HStack(spacing: 12) {
				VStack(spacing: 1) {
					LineBadge(line: line, height: 28, maxWidth: 70)
					if let direction = journey.direction { Text(direction == "OUTBOUND" ? "Aller" : "Retour").font(.achemine(.caption2)) }
				}
				.frame(minWidth: 48)
				VStack(alignment: .leading, spacing: 0) {
					endpoint(journey.origin, timeZone)
					endpoint(journey.terminus, timeZone)
					HStack(spacing: 4) {
						Image(systemName: "eye")
						Text(journey.ongoing
							? "Vu depuis \(journey.startedAt.time(in: timeZone))"
							: "Vu de \(journey.startedAt.time(in: timeZone)) à \(journey.updatedAt.time(in: timeZone))")
						if let number = journey.voitureNumber { Text("· voiture \(number)") }
					}
					.font(.achemine(.caption)).opacity(0.85).lineLimit(1)
				}
			}
			.padding(.vertical, 5)
		}
		.linked(to: hasDetails ? .journeyActivity(journey.id) : .line(journey.lineId))
	}

	private func endpoint(_ endpoint: JourneyActivity.Endpoint, _ timeZone: TimeZone) -> some View {
		HStack(alignment: .firstTextBaseline, spacing: 8) {
			Text(endpoint.aimedTime.time(in: timeZone)).font(.achemine(.subheadline, bold: true))
			Text(endpoint.name ?? "Arrêt inconnu").font(.achemine(.subheadline)).lineLimit(1)
		}
	}
}

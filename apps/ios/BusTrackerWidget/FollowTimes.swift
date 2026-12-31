import SwiftUI

struct StopTime: View {
	let follow: Follow
	let stop: FollowAttributes.ContentState.Stop
	var isPassed = false
	var delay: Int?
	var isCentered = true
	var showsRealtime = true

	private var isRealtime: Bool { stop.isRealtime && !follow.isStale && !isPassed }

	var body: some View {
		HStack(alignment: .top, spacing: 1) {
			if isRealtime, showsRealtime { RealtimeMark() }
			if !isPassed, follow.countsDown(to: stop) {
				LiveMinutes(until: stop.date)
			} else {
				Text(stop.localTime)
			}
			if !isCentered {
				if isRealtime, let delay { DelayMark(minutes: delay, style: .caption2) }
			} else if isRealtime, showsRealtime {
				RealtimeMark().hidden().overlay(alignment: .topLeading) {
					if let delay { DelayMark(minutes: delay, style: .caption2).fixedSize() }
				}
			}
		}
		.lineLimit(1)
		.foregroundStyle(isRealtime ? Color.onTime : .white.opacity(isPassed ? 0.5 : follow.isStale ? 0.6 : 1))
	}
}

struct LiveMinutes: View {
	private let format: SystemFormatStyle.Timer
	private let reservedMinutes: Int

	init(until date: Date) {
		let now = Date.now
		format = .timer(countingDownIn: now..<max(now, date), showsHours: false, maxFieldCount: 1, maxPrecision: .seconds(60))
		reservedMinutes = max(0, Int(date.timeIntervalSince(now) / 60))
	}

	init(since date: Date) {
		format = .timer(countingUpIn: date..<date.addingTimeInterval(86_400), showsHours: false, maxFieldCount: 1, maxPrecision: .seconds(60))
		reservedMinutes = max(0, Int(-date.timeIntervalSinceNow / 60)) + Int(FollowAttributes.updateLifetime / 60)
	}

	var body: some View {
		Text(Measurement(value: Double(reservedMinutes), unit: UnitDuration.minutes)
			.formatted(.measurement(width: .abbreviated, usage: .asProvided).locale(.interface)))
			.padding(.trailing, 2)
			.hidden()
			.overlay(alignment: .leading) { Text(.currentDate, format: format).textVariant(.sizeDependent).multilineTextAlignment(.leading) }
	}
}

struct RecordedTime: View {
	let follow: Follow

	var body: some View {
		if let recordedAt = follow.state.recordedAt, !follow.state.isOver {
			let date = Date(timeIntervalSince1970: TimeInterval(recordedAt))
			let isAbsolute = follow.settings.recordedTimeFormat.isAbsolute(date, at: .now)
			HStack(spacing: 3) {
				Image(systemName: "clock").font(.caption2.bold()).accessibilityLabel("Heure de relevé")
				if isAbsolute { Text(date.formatted(Date.preciseTimePattern)) } else { LiveMinutes(since: date) }
			}
			.font(.achemine(.footnote, bold: true))
			.lineLimit(1)
			.foregroundStyle(follow.isStale ? Color.doubtful : .white)
			.layoutPriority(1)
			.accessibilityElement(children: .combine)
		}
	}
}

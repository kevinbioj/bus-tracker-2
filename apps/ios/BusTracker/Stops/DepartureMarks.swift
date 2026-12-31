import SwiftUI

struct DepartureTime: View {
	let departure: Departure
	let format: TimeFormat
	let now: Date

	var body: some View {
		TimeMark(text: departure.timeLabel(format, now: now).text, isRealtime: departure.isRealtime, isStruck: departure.isSkipped)
	}
}

struct MissionCode: View {
	let code: String

	var body: some View { Text(code).font(.caption2.monospaced().bold()).foregroundStyle(.secondary) }
}

struct OnDemandMark: View {
	let onDemand: OnDemand

	var body: some View {
		Image(systemName: onDemand.symbol).font(.caption2).foregroundStyle(.secondary).accessibilityLabel(onDemand.label)
	}
}

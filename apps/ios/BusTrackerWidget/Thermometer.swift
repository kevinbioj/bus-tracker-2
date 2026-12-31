import SwiftUI

struct Thermometer: View {
	private static let timeHeight = 20.0
	private static let rowSpacing = 3.0
	private static let trackHeight = 14.0
	private static let trackWidth = 4.0
	private static let outlineWidth = 0.75
	private static let markerSize = 20.0
	private static let markerMargin = 2.0

	let follow: Follow

	private var passedCount: Int { follow.state.passedStops?.count ?? 0 }
	private var stops: [FollowAttributes.ContentState.Stop] { (follow.state.passedStops ?? []) + follow.state.stops }
	private var last: Int { stops.count - 1 }
	private var color: Color { follow.color }
	private var outline: Color { follow.outline }

	private var stations: [Station] {
		stops.indices.map { index in
			let stop = stops[index]
			let namesakes = stops[(index + 1)...].count { $0.name == stop.name }
			return .init(id: "\(stop.name)#\(namesakes)", stop: stop, isPassed: index < passedCount, isNext: index == passedCount,
				isOrigin: index == 0 && index != last && follow.state.startsAtOrigin == true, isLast: index == last)
		}
	}

	var body: some View {
		HStack(alignment: .top, spacing: 0) {
			ForEach(stations) { station in
				VStack(alignment: station.alignment, spacing: Self.rowSpacing) {
					StopTime(follow: follow, stop: station.stop, isPassed: station.isPassed, delay: station.isNext ? follow.state.delay : nil, isCentered: station.alignment == .center)
						.font(.achemine(station.isNext ? .callout : .footnote, bold: true))
						.frame(height: Self.timeHeight, alignment: .bottom)
					dot(station)
					name(of: station)
						.font(.achemine(.caption, bold: station.isNext || station.isLast))
						.foregroundStyle(.white.opacity(station.isPassed ? 0.5 : station.isNext || station.isLast ? 1 : 0.65))
						.multilineTextAlignment(station.isLast ? .trailing : station.isOrigin ? .leading : .center)
						.lineLimit(3)
						.minimumScaleFactor(0.85)
						.padding(.horizontal, station.alignment == .center ? 1 : 0)
				}
				.frame(maxWidth: .infinity, alignment: .init(horizontal: station.alignment, vertical: .center))
				.accessibilityElement(children: .combine)
				.transition(.asymmetric(
					insertion: .move(edge: .trailing).combined(with: .opacity), removal: .move(edge: .leading).combined(with: .opacity)))
			}
		}
		.background(alignment: .top) { onTrack { track($0) } }
		.overlay(alignment: .top) { onTrack { marker.position(x: $0.marker, y: Self.trackHeight / 2) } }
		.animation(.smooth(duration: 1), value: follow.state)
	}

	private func name(of station: Station) -> Text {
		guard !station.isPassed, let platform = station.stop.platform else { return Text(station.stop.name) }
		let badge = TagDrawing(text: platform, colors: .init(fill: "FFFFFF", text: "000000"), fontSize: 9, margin: 3, minimumWidth: 13).image
		return Text("\(station.stop.name + "\u{A0}")\(Text(Image(uiImage: badge)).baselineOffset(-2).accessibilityLabel("Quai \(platform)"))")
	}

	private func dot(_ station: Station) -> some View {
		Circle()
			.fill(Color.systemBackground)
			.strokeBorder(station.isPassed ? follow.passedColor : color, lineWidth: 3)
			.background { Circle().fill(station.isPassed ? .clear : outline).padding(-Self.outlineWidth) }
			.frame(width: station.size, height: station.size)
			.frame(height: Self.trackHeight)
	}

	private struct Layout {
		let beginning: Double
		let marker: Double
		let solidEnd: Double
		let end: Double
	}

	private func layout(in width: Double) -> Layout {
		let column = width / Double(max(1, stops.count))
		let startsAtOrigin = follow.state.startsAtOrigin == true && last > 0
		let beginning = startsAtOrigin ? Station.regularSize / 2 : 0
		let end = width - Station.lastSize / 2
		let center = { (index: Int) in index == last ? end : index == 0 && startsAtOrigin ? beginning : column * (Double(index) + 0.5) }
		let next = center(passedCount)
		let clearance = Self.markerSize / 2 + Self.markerMargin
		let from = passedCount == 0 ? Self.markerSize / 2 : center(passedCount - 1) + Station.regularSize / 2 + clearance
		let to = next - (passedCount == last ? Station.lastSize : Station.regularSize) / 2 - clearance
		let isAtStation = follow.state.isAtStop || (passedCount == 0 && startsAtOrigin)
		return .init(
			beginning: beginning, marker: isAtStation ? next : from + progress * max(0, to - from),
			solidEnd: skipsStops ? center(last - 1) : end, end: end)
	}

	private func onTrack<Content: View>(@ViewBuilder _ content: @escaping (Layout) -> Content) -> some View {
		GeometryReader { geometry in
			content(layout(in: geometry.size.width)).frame(width: geometry.size.width, height: geometry.size.height, alignment: .leading)
		}
		.frame(height: Self.trackHeight)
		.padding(.top, Self.timeHeight + Self.rowSpacing)
	}

	private func track(_ layout: Layout) -> some View {
		ZStack(alignment: .leading) {
			Capsule()
				.fill(follow.passedColor)
				.frame(width: max(0, layout.marker - layout.beginning), height: Self.trackWidth)
				.offset(x: layout.beginning)
			Rectangle()
				.fill(color)
				.frame(width: max(0, layout.solidEnd - layout.marker), height: Self.trackWidth)
				.background { Rectangle().fill(outline).padding(.vertical, -Self.outlineWidth) }
				.offset(x: layout.marker)
			if skipsStops {
				skippedStops
					.frame(width: layout.end - layout.solidEnd - Station.lastSize)
					.offset(x: layout.solidEnd + Station.lastSize / 2)
			}
		}
	}

	private var marker: some View {
		Chevron()
			.stroke(follow.markColor, style: .init(lineWidth: 1.75, lineCap: .round, lineJoin: .round))
			.frame(width: 4.6, height: 8)
			.offset(x: 0.95)
			.frame(width: Self.markerSize, height: Self.markerSize)
			.background(color, in: .circle)
			.background { Circle().fill(outline).padding(-Self.outlineWidth) }
			.accessibilityHidden(true)
	}

	private var skipsStops: Bool { follow.state.hiddenStopCount > 0 }

	private var skippedStops: some View {
		HStack(spacing: 0) {
			gap
			Text(verbatim: "+\(follow.state.hiddenStopCount)")
				.font(.achemine(.caption2, bold: true))
				.foregroundStyle(.secondary)
				.fixedSize()
				.frame(width: 22)
				.accessibilityLabel("\(follow.state.hiddenStopCount) arrêts intermédiaires")
			gap
		}
	}

	private var gap: some View {
		ZStack {
			dots(outline, lineWidth: Self.trackWidth + 2 * Self.outlineWidth)
			dots(color, lineWidth: Self.trackWidth)
		}
		.frame(height: Self.trackWidth)
		.padding(.horizontal, 3)
	}

	private func dots(_ color: Color, lineWidth: Double) -> some View {
		HorizontalLine().stroke(color, style: .init(lineWidth: lineWidth, lineCap: .round, dash: [0, 7]))
	}

	private var progress: Double {
		guard let departedAt = follow.state.departedAt, let next = follow.state.stops.first?.time, departedAt < next else { return 0 }
		return min(max((Date.now.timeIntervalSince1970 - Double(departedAt)) / Double(next - departedAt), 0), 1)
	}
}

private struct Station: Identifiable {
	static let regularSize = 12.0
	static let lastSize = 14.0

	let id: String
	let stop: FollowAttributes.ContentState.Stop
	let isPassed: Bool
	let isNext: Bool
	let isOrigin: Bool
	let isLast: Bool

	var size: Double { isLast ? Self.lastSize : Self.regularSize }
	var alignment: HorizontalAlignment { isLast ? .trailing : isOrigin ? .leading : .center }
}

private struct Chevron: Shape {
	func path(in rect: CGRect) -> Path {
		Path {
			let tip = CGPoint(x: rect.maxX, y: rect.midY)
			$0.move(to: .init(x: rect.minX, y: rect.minY))
			$0.addArc(tangent1End: tip, tangent2End: .init(x: rect.minX, y: rect.maxY), radius: 1.5)
			$0.addLine(to: .init(x: rect.minX, y: rect.maxY))
		}
	}
}

private struct HorizontalLine: Shape {
	func path(in rect: CGRect) -> Path {
		Path {
			$0.move(to: .init(x: rect.minX, y: rect.midY))
			$0.addLine(to: .init(x: rect.maxX, y: rect.midY))
		}
	}
}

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
			if !follow.isStale, !isPassed, !WidgetSettings.current.timeFormat.isAbsolute(stop.date, at: .now) {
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
	private static let updateLifetime = 5

	private let format: SystemFormatStyle.Timer
	private let reservedMinutes: Int

	init(until date: Date) {
		let now = Date.now
		format = .timer(countingDownIn: now..<max(now, date), showsHours: false, maxFieldCount: 1, maxPrecision: .seconds(60))
		reservedMinutes = max(0, Int(date.timeIntervalSince(now) / 60))
	}

	init(since date: Date) {
		format = .timer(countingUpIn: date..<date.addingTimeInterval(86_400), showsHours: false, maxFieldCount: 1, maxPrecision: .seconds(60))
		reservedMinutes = max(0, Int(-date.timeIntervalSinceNow / 60)) + Self.updateLifetime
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
			let isAbsolute = (WidgetSettings.current.recordedTimeFormat ?? .auto).isAbsolute(date, at: .now)
			HStack(spacing: 3) {
				Image(systemName: "clock").font(.caption2.bold()).accessibilityLabel("Heure de relevé")
				if isAbsolute { Text(date.formatted("HH:mm:ss")) } else { LiveMinutes(since: date) }
			}
			.font(.achemine(.footnote, bold: true))
			.lineLimit(1)
			.foregroundStyle(follow.isStale ? Color.doubtful : .white)
			.layoutPriority(1)
			.accessibilityElement(children: .combine)
		}
	}
}

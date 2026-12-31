import ActivityKit
import SwiftUI
import WidgetKit

struct FollowActivityWidget: Widget {
	var body: some WidgetConfiguration {
		ActivityConfiguration(for: FollowAttributes.self) { context in
			FollowView(follow: .init(context.state, isStale: context.isStale))
				.activityBackgroundTint(.black.opacity(0.8))
				.activitySystemActionForegroundColor(.white)
				.widgetURL(AppLink.journey(context.attributes.journeyId))
		} dynamicIsland: { context in
			let follow = Follow(context.state, isStale: context.isStale)
			return DynamicIsland {
				DynamicIslandExpandedRegion(.leading) {
					HStack(spacing: 6) {
						FollowedLine(line: follow.state.line, height: 26, maxWidth: 64)
						FollowStatus(follow: follow, isShort: true)
					}
					.padding(.leading, 6)
				}
				DynamicIslandExpandedRegion(.trailing) {
					RecordedTime(follow: follow).frame(height: 26).padding(.trailing, 6)
				}
				DynamicIslandExpandedRegion(.bottom) {
					FollowProgress(follow: follow).padding(.top, 6).dynamicTypeSize(...DynamicTypeSize.large)
				}
			} compactLeading: {
				FollowedLine(line: follow.state.line, height: 22, maxWidth: 52)
			} compactTrailing: {
				CompactTime(follow: follow)
			} minimal: {
				FollowedLine(line: follow.state.line, height: 20, maxWidth: 24)
			}
			.widgetURL(AppLink.journey(context.attributes.journeyId))
			.keylineTint(follow.color)
		}
	}
}

struct Follow {
	let state: FollowAttributes.ContentState
	let isStale: Bool
	let settings = WidgetSettings.current

	init(_ state: FollowAttributes.ContentState, isStale: Bool) {
		self.state = state
		self.isStale = isStale && !state.isOver
	}

	private var lineColor: UIColor { state.line?.colors.background ?? .ink }
	private var isBarelyVisible: Bool { lineColor.luma < 0.2 }

	func countsDown(to stop: FollowAttributes.ContentState.Stop) -> Bool { !isStale && !settings.timeFormat.isAbsolute(stop.date, at: .now) }

	var color: Color { Color(lineColor) }
	var markColor: Color { Color(state.line?.colors.foreground ?? .white) }
	var passedColor: Color { isBarelyVisible ? .white.opacity(0.2) : color.opacity(0.3) }
	var outline: Color { isBarelyVisible ? .white.opacity(0.7) : .clear }
}

private struct FollowView: View {
	let follow: Follow

	var body: some View {
		VStack(alignment: .leading, spacing: 10) {
			HStack(spacing: 10) {
				FollowedLine(line: follow.state.line, height: 28, maxWidth: 88)
				VStack(alignment: .leading, spacing: 0) {
					HStack(spacing: 8) {
						Text(follow.state.destination ?? String(localized: "Destination inconnue"))
							.font(.achemine(.headline, bold: true))
							.minimumScaleFactor(0.8)
						Spacer(minLength: 0)
						RecordedTime(follow: follow)
					}
					FollowStatus(follow: follow)
				}
				.lineLimit(1)
			}
			FollowProgress(follow: follow)
		}
		.padding(.horizontal, 14)
		.padding(.vertical, 12)
		.foregroundStyle(.white)
		.environment(\.colorScheme, .dark)
		.dynamicTypeSize(...DynamicTypeSize.large)
	}
}

private struct FollowProgress: View {
	let follow: Follow

	var body: some View {
		if follow.state.isOver {
			Label("Course terminée", systemImage: "flag.checkered").font(.achemine(.callout)).foregroundStyle(.secondary)
		} else if !follow.state.stops.isEmpty {
			Thermometer(follow: follow)
		}
	}
}

private struct FollowedLine: View {
	let line: FollowAttributes.ContentState.Line?
	let height: CGFloat
	let maxWidth: CGFloat

	var body: some View {
		if let line {
			LineMark(
				number: line.number, colors: line.colors, label: String(localized: "Ligne \(line.number)"),
				picture: line.cartridgeHref.flatMap { LinePictures.picture($0, fitting: .init(width: maxWidth, height: height)) },
				height: height, maxWidth: maxWidth)
		} else {
			Image(systemName: "bus.fill")
		}
	}
}

private struct FollowStatus: View {
	let follow: Follow
	var isShort = false

	private var vehicle: Text? {
		let isTrain = follow.state.type == .rail
		let number = isTrain || follow.settings.showsVehicleNumber ? follow.state.vehicleNumber : nil
		guard let number else { return follow.state.missionCode.map { Text($0).font(.footnote.monospaced()) } }
		return Text(isShort && !isTrain ? String(localized: "n°\(number)") : follow.state.type.title(number: number))
	}

	private var voiture: String? {
		!isShort && follow.settings.showsVoitureNumber ? follow.state.voitureNumber : nil
	}

	private var isDwelling: Bool { !isShort && follow.state.isAtStop && !follow.state.stops.isEmpty }

	@ViewBuilder private func dwell(withDeparture: Bool) -> some View {
		let place = follow.state.lineType.dwellPlace
		if withDeparture, follow.state.stops.count > 1, let stop = follow.state.stops.first {
			if !follow.countsDown(to: stop) {
				Text("\(place), départ à \(stop.localTime)")
			} else if follow.state.isImminent == true || stop.isImminent(at: .now) {
				Text("\(place), départ imminent")
			} else {
				HStack(spacing: 3) {
					Text("\(place), départ dans")
					LiveMinutes(until: stop.date)
				}
			}
		} else {
			Text(place)
		}
	}

	var body: some View {
		Group {
			if follow.isStale {
				Label(isShort ? "Interrompu" : "Suivi interrompu", systemImage: "wifi.exclamationmark").foregroundStyle(Color.doubtful)
			} else {
				ViewThatFits(in: .horizontal) {
					parts(withDeparture: true)
					parts(withDeparture: false)
				}
			}
		}
		.font(.achemine(.footnote))
		.lineLimit(1)
	}

	private func parts(withDeparture: Bool) -> some View {
		HStack(spacing: 4) {
			if let vehicle { vehicle.foregroundStyle(.secondary) }
			if let voiture {
				Text(voiture)
					.font(.caption2.monospaced().bold())
					.padding(.horizontal, 4)
					.frame(height: 16)
					.background(.primary.opacity(0.18), in: .rect(cornerRadius: 4))
					.accessibilityLabel("Voiture \(voiture)")
			}
			if isDwelling, vehicle != nil || voiture != nil { Text(verbatim: "•").foregroundStyle(.secondary) }
			if isDwelling { dwell(withDeparture: withDeparture) }
		}
	}
}

private struct CompactTime: View {
	let follow: Follow

	var body: some View {
		Group {
			if let next = follow.state.stops.first, !follow.state.isOver {
				StopTime(follow: follow, stop: next, showsRealtime: false)
			} else {
				Image(systemName: "flag.checkered")
			}
		}
		.font(.achemine(.subheadline, bold: true))
		.lineLimit(1)
		.minimumScaleFactor(0.8)
	}
}

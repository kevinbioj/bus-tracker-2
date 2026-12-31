import ActivityKit
import Foundation

nonisolated enum FollowedJourney: Equatable, Sendable {
	case none, pending, gone
	case running(id: String, state: FollowAttributes.ContentState, seenAt: Date)
}

struct FollowedSchedule {
	let date: JourneyDate
	let calls: [Call]
}

final class FollowActivity {
	private static let lifetime = 300.0
	private static let confirmationInterval = 60.0
	private static let registrationRetryDelay = 10.0

	private var activity: Activity<FollowAttributes>?
	private var updatedAt = Date.distantPast
	private var registration: Task<Void, Never>?
	private var token: String?

	init() {
		for found in Activity<FollowAttributes>.activities {
			let isShown = found.activityState == .active || found.activityState == .stale
			if isShown, activity == nil { adopt(found) } else { Self.end(found) }
		}
	}

	var journeyId: String? { activity?.attributes.journeyId }
	func state(of journeyId: String) -> FollowAttributes.ContentState? { journeyId == self.journeyId ? activity?.content.state : nil }

	func show(_ journey: FollowedJourney) {
		switch journey {
		case .pending: break
		case .none, .gone: stop()
		case .running(let id, let state, _):
			if id != journeyId {
				stop()
				start(id, state)
			} else {
				update(state)
			}
		}
	}

	private func start(_ journeyId: String, _ state: FollowAttributes.ContentState) {
		guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }
		do {
			let started = try Activity.request(attributes: FollowAttributes(journeyId: journeyId), content: content(state), pushType: .token)
			adopt(started)
			if let href = state.line?.cartridgeHref, !SharedImages.contains(href) {
				Task {
					guard await ImageStore.shared.image(href) != nil, activity?.id == started.id else { return }
					refresh()
				}
			}
		} catch {
			print("✘ Activité en direct refusée :", error)
		}
	}

	private func update(_ state: FollowAttributes.ContentState) {
		guard let activity else { return }
		guard state != activity.content.state || updatedAt.timeIntervalSinceNow < -Self.confirmationInterval else { return }
		let content = content(state)
		Task { await activity.update(content) }
	}

	func refresh() {
		guard let activity else { return }
		let content = content(activity.content.state)
		Task { await activity.update(content) }
	}

	private func content(_ state: FollowAttributes.ContentState) -> ActivityContent<FollowAttributes.ContentState> {
		updatedAt = .now
		return .init(state: state, staleDate: .now.addingTimeInterval(Self.lifetime))
	}

	private func stop() {
		guard let activity else { return }
		registration?.cancel()
		if let token { Task { await API.send(.unregisterActivity(token: token)) } }
		Self.end(activity)
		(self.activity, registration, token) = (nil, nil, nil)
	}

	private static func end(_ activity: Activity<FollowAttributes>) {
		Task { await activity.end(nil, dismissalPolicy: .immediate) }
	}

	// MARK: Serveur

	private func adopt(_ activity: Activity<FollowAttributes>) {
		self.activity = activity
		registration = Task { [weak self] in
			for await data in activity.pushTokenUpdates {
				let token = data.map { String(format: "%02x", $0) }.joined()
				self?.token = token
				await Self.register(token, for: activity.attributes.journeyId)
			}
		}
	}

	private static func register(_ token: String, for journeyId: String) async {
		while !Task.isCancelled {
			let status = await API.send(.registerActivity(token: token, journeyId: journeyId))
			if let status, status < 500 || status == 501 { return }
			try? await Task.sleep(for: .seconds(registrationRetryDelay))
		}
	}
}

nonisolated extension Command {
	fileprivate static func registerActivity(token: String, journeyId: String) -> Command {
		.init("POST", "live-activities", body: ["token": token, "journeyId": journeyId])
	}

	fileprivate static func unregisterActivity(token: String) -> Command { .init("DELETE", "live-activities", token) }
}

extension FollowAttributes.ContentState {
	private static let shownStops = 4
	private static let minimumShownStops = 3

	init(_ journey: Journey, line: BusTracker.Line?, scheduled: [Call], previous: Self?, now: Date = .now) {
		let calls = journey.calls.filter { $0.callStatus != .skipped }
		let states = calls.enumerated().map { index, call in
			CallState(
				call: call, lineType: line?.type, isAdded: journey.isAdded, isCurrent: index == 0, isLast: index == calls.count - 1, now: now)
		}
		let shown = states.count > Self.shownStops ? states.prefix(Self.shownStops - 1) + states.suffix(1) : states
		let served = journey.servedCalls(scheduled: scheduled)
		let shownServed = served.suffix(max(0, Self.minimumShownStops - shown.count))
		let firstShown = shownServed.first ?? calls.first
		let startsAtOrigin = firstShown?.stopOrder == (served.first ?? calls.first)?.stopOrder && (!scheduled.isEmpty || firstShown?.stopOrder == 0)
		let isAtStop = states.first?.isStopped(after: previous) ?? false
		self.init(
			line: line.map {
				.init(number: $0.shortNumber, cartridgeHref: $0.cartridgeHref, color: $0.color, textColor: $0.textColor, type: $0.type?.rawValue)
			},
			destination: journey.headsign, vehicleNumber: journey.vehicle?.number, vehicleType: journey.vehicle?.type?.rawValue,
			missionCode: journey.missionCode, voitureNumber: journey.voitureNumber,
			delay: states.first?.delay, departedAt: served.last.map { Int($0.departure.best.date.timeIntervalSince1970) },
			recordedAt: Int(journey.position.recordedAt.date.timeIntervalSince1970),
			passedStops: shownServed.map { Stop($0, at: $0.departure) },
			stops: shown.map { Stop($0.call, at: $0.time) }, hiddenStopCount: states.count - shown.count, startsAtOrigin: startsAtOrigin,
			isAtStop: isAtStop,
			isImminent: isAtStop && (states.first?.time.best.date.timeIntervalSince(now) ?? .infinity) < 60, isOver: false)
	}
}

extension CallState {
	fileprivate func isStopped(after previous: FollowAttributes.ContentState?) -> Bool {
		hasArrived ?? (call.departure.best.date <= now && previous?.isAtStop == true && previous?.stops.first?.name == call.stopName)
	}
}

extension FollowAttributes.ContentState.Stop {
	fileprivate init(_ call: Call, at time: Call.Time) {
		self.init(
			name: call.stopName, platform: call.platformName, time: Int(time.best.date.timeIntervalSince1970), localTime: time.best.localTime,
			isRealtime: time.expected != nil)
	}
}

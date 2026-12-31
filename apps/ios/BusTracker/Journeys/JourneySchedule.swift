extension AppModel {
	func schedule(of journey: Journey) -> JourneyCalls? { journey.date.flatMap { schedules[$0] } }

	func keepSchedulesInSync() {
		var loading: Task<Void, Never>?
		keep(\.scheduledDate) { model, date in
			loading?.cancel()
			loading = date.map { date in Task { await model.loadSchedule(on: date) } }
		}
	}

	private var scheduledDate: JourneyDate? {
		guard let journey = activeJourney?.details.value, !journey.calls.isEmpty else { return nil }
		return journey.date
	}

	private func loadSchedule(on date: JourneyDate) async {
		await retry(every: 30) {
			guard let stopRef = activeJourney?.details.value?.calls.first?.stopRef else { return true }
			guard let found = await API.fetch(date.scheduledCalls(from: stopRef)) else { return nil }
			schedules[date] = found
			return true
		}
	}
}

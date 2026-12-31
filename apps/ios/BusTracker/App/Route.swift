enum AppTab: Hashable { case map, data, settings, search }

enum SheetRoute: Hashable {
	case journey(String)
	case stop(String)
	case nearby
	case liveLines
	case scheduledJourney(ScheduledJourney)

	var journeyId: String? { if case .journey(let id) = self { id } else { nil } }
	var stopRef: String? { if case .stop(let ref) = self { ref } else { nil } }
}

enum DataRoute: Hashable {
	case region(Int)
	case network(Int)
	case line(Int)
	case vehicle(Int)
	case journeyActivity(Int)
}

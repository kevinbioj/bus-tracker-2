enum AppTab: Hashable { case map, data, settings, search }

enum Route: Hashable {
	case journey(String)
	case stop(String)
	case nearby
	case liveLines
	case region(Int)
	case network(Int)
	case line(Int)
	case vehicle(Int)
	case journeyActivity(Int)
	case scheduledJourney(ScheduledJourney)

	var journeyId: String? { if case .journey(let id) = self { id } else { nil } }
	var stopRef: String? { if case .stop(let ref) = self { ref } else { nil } }

	/// Élément qui a sa place sur la carte, et qu'on veut donc voir à côté de sa fiche.
	var isOnMap: Bool {
		switch self {
		case .journey, .stop, .nearby, .liveLines, .scheduledJourney: true
		case .region, .network, .line, .vehicle, .journeyActivity: false
		}
	}
}

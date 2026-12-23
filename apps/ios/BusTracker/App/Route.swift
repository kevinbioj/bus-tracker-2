enum AppTab: Hashable { case map, data, settings, search }

/// Écrans empilables, aussi bien dans un onglet que dans la feuille posée sur la carte.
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

	/// Élément qui a sa place sur la carte, et qu'on veut donc voir à côté de sa fiche.
	var isOnMap: Bool {
		switch self {
		case .journey, .stop, .nearby, .liveLines: true
		case .region, .network, .line, .vehicle, .journeyActivity: false
		}
	}
}

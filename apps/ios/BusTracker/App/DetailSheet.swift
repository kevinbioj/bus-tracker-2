import CoreLocation
import SwiftUI

/// Feuille posée sur la carte : une racine et ce qu'on y empile.
struct DetailSheet {
	static let compactHeight: CGFloat = 250
	static let compact = PresentationDetent.height(compactHeight)

	private(set) var root: Route?
	var path: [Route] = []
	var detent = Self.compact
	/// Rien tant que la recherche de départs à proximité n'a pas commencé.
	var nearbyOrigin: NearbyOrigin?
	/// Élément à centrer dès que sa position est connue.
	var awaitingCenter: Route?
	var following: Following?

	struct Following: Equatable {
		let journeyId: String
		/// Zoom visé, et non celui de l'instant : une mise à jour peut tomber en pleine animation.
		let zoom: Double
	}

	private var stack: [Route] { (root.map { [$0] } ?? []) + path }
	var top: Route? { path.last ?? root }
	var isCompact: Bool { detent == Self.compact }

	/// Le véhicule reste suivi et tracé pendant qu'on consulte un arrêt empilé par-dessus sa fiche.
	var journeyId: String? { stack.reversed().lazy.compactMap { if case .journey(let id) = $0 { id } else { nil } }.first }
	var stopRef: String? { stack.reversed().lazy.compactMap { if case .stop(let ref) = $0 { ref } else { nil } }.first }

	/// Les départs à proximité se cherchent là où pointe le repère, et non autour de l'utilisateur.
	var isNearbyAroundMap: Bool {
		if top == .nearby, case .map = nearbyOrigin { true } else { false }
	}

	var isFollowing: Bool { following != nil && following?.journeyId == journeyId }

	mutating func open(_ route: Route) {
		if route == root {
			path = []
			return
		}
		let openingDetent: PresentationDetent = if case .journey = route { Self.compact } else { .medium }
		self = .init(root: route, detent: root == nil ? openingDetent : detent)
	}

	mutating func push(_ route: Route) {
		path.append(route)
		detent = route.isOnMap ? .medium : .large
	}

	func covered(of mapHeight: CGFloat) -> CGFloat {
		if root == nil { return 0 }
		return isCompact ? Self.compactHeight : mapHeight / 2
	}
}

enum NearbyOrigin {
	case user(CLLocationCoordinate2D), map(CLLocationCoordinate2D)

	var coordinate: CLLocationCoordinate2D {
		switch self {
		case .user(let coordinate), .map(let coordinate): coordinate
		}
	}
}

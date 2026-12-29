import SwiftUI

struct DetailSheet {
	/// Laisse voir le prochain arrêt en entier sous la girouette, avec de quoi respirer s'il est le dernier.
	static let compactHeight: CGFloat = 262
	static let compact = PresentationDetent.height(compactHeight)
	static let dockedWidth: CGFloat = 380
	static let dockedMargin: CGFloat = 12
	/// Filtre actif, posé au bas de la carte quand la fiche est ancrée.
	static let dockedFilterHeight: CGFloat = 50
	static let dockedFilterMargin: CGFloat = 14
	/// Largeur de fenêtre à partir de laquelle la fiche s'ancre à côté de la carte, au lieu de la recouvrir.
	static let dockingWidth: CGFloat = 740

	private(set) var root: Route?
	var path: [Route] = []
	/// Change quand une autre fiche remplace des écrans empilés : les dépiler jouerait l'animation du retour.
	private(set) var stackId = 0
	var detent = Self.compact
	var nearbyOrigin: NearbyOrigin?
	var awaitingCenter: Route?
	var following: Following?

	struct Following: Equatable {
		let journeyId: String
		/// Zoom visé, et non celui de l'instant : une mise à jour peut tomber en pleine animation.
		var zoom: Double
	}

	private var stack: [Route] { (root.map { [$0] } ?? []) + path }
	var top: Route? { path.last ?? root }
	var isCompact: Bool { detent == Self.compact }

	/// Le véhicule reste suivi et tracé pendant qu'on consulte un arrêt empilé par-dessus sa fiche.
	var journeyId: String? { stack.compactMap(\.journeyId).last }
	var stopRef: String? { stack.compactMap(\.stopRef).last }

	var isNearbyAroundMap: Bool { top == .nearby && nearbyOrigin?.followsMap == true }

	var isFollowing: Bool { following != nil && following?.journeyId == journeyId }

	mutating func open(_ route: Route) {
		if route == root {
			path = []
			return
		}
		let openingDetent: PresentationDetent = if case .journey = route { Self.compact } else { .medium }
		self = .init(root: route, stackId: path.isEmpty ? stackId : stackId + 1, detent: root == nil ? openingDetent : detent)
	}

	mutating func close() { self = .init(stackId: stackId) }

	mutating func push(_ route: Route) {
		path.append(route)
		detent = route.isOnMap ? .medium : .large
		awaitingCenter = route
	}

	/// Arrêt de la course affichée : par-dessus sa fiche, à la place de celui qu'on y consultait.
	mutating func consult(_ stop: Route) {
		path.removeSubrange((path.lastIndex { $0.journeyId != nil } ?? -1) + 1..<path.count)
		path.append(stop)
		detent = .medium
	}

	func covered(of mapSize: CGSize, isDocked: Bool) -> UIEdgeInsets {
		if root == nil { return .zero }
		if isDocked { return .init(top: 0, left: Self.dockedWidth + 2 * Self.dockedMargin, bottom: 0, right: 0) }
		return .init(top: 0, left: 0, bottom: isCompact ? Self.compactHeight : mapSize.height / 2, right: 0)
	}
}

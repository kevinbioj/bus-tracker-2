import SwiftUI

struct DetailSheet {
	/// Laisse voir le prochain arrêt en entier sous la girouette, avec de quoi respirer s'il est le dernier.
	static let compactHeight: CGFloat = 262
	static let compact = PresentationDetent.height(compactHeight)
	static let dockedWidth: CGFloat = 380
	static let dockedMargin: CGFloat = 12
	static let dockingWidth: CGFloat = 740

	private(set) var root: SheetRoute?
	private(set) var path: [SheetRoute] = []
	/// Change quand une autre fiche remplace des écrans empilés : les dépiler jouerait l'animation du retour.
	private(set) var stackId = 0
	var detent = Self.compact
	var nearbyOrigin: NearbyOrigin?
	var awaitingCenter: SheetRoute?
	var following: Following?

	struct Following: Equatable {
		static let minimumZoom = 15.0

		let journeyId: String
		var zoom: Double
	}

	private var stack: [SheetRoute] { (root.map { [$0] } ?? []) + path }
	var top: SheetRoute? { path.last ?? root }
	var isCompact: Bool { detent == Self.compact }

	var journeyId: String? { stack.compactMap(\.journeyId).last }
	var stopRef: String? { stack.compactMap(\.stopRef).last }

	var isNearbyAroundMap: Bool { top == .nearby && nearbyOrigin?.followsMap == true }

	var isFollowing: Bool { following != nil && following?.journeyId == journeyId }

	var showsFollowed: Bool { following.map { top == .journey($0.journeyId) } ?? false }

	mutating func open(_ route: SheetRoute) {
		if route == root {
			path = []
			return
		}
		let openingDetent: PresentationDetent = if case .journey = route { Self.compact } else { .medium }
		self = .init(root: route, stackId: path.isEmpty ? stackId : stackId + 1, detent: root == nil ? openingDetent : detent)
	}

	mutating func close() { self = .init(stackId: stackId) }

	mutating func push(_ route: SheetRoute) {
		path.append(route)
		detent = .medium
		awaitingCenter = route
	}

	/// SwiftUI dépile les écrans de lui-même au retour.
	mutating func replacePath(with path: [SheetRoute]) {
		let isReturning = path.count < self.path.count
		self.path = path
		if isReturning, !showsFollowed { awaitingCenter = top }
	}

	mutating func consult(_ stop: SheetRoute) {
		path.removeSubrange((path.lastIndex { $0.journeyId != nil } ?? -1) + 1..<path.count)
		path.append(stop)
		detent = .medium
	}

	mutating func returnToFollowed(_ route: SheetRoute) -> Bool {
		guard isFollowing, route.journeyId == journeyId, let index = stack.lastIndex(of: route) else { return false }
		path = Array(path.prefix(index))
		return true
	}

	func height(in mapSize: CGSize) -> CGFloat { isCompact ? Self.compactHeight : mapSize.height / 2 }
}

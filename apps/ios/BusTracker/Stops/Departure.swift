import SwiftUI

nonisolated struct Departure: Decodable, Equatable, Sendable {
	let stopRef: String
	let stopName: String
	let platformName: String?
	let lineId: Int?
	let lineNetworkId: Int?
	/// Absent si le provider ne l'annonce pas encore.
	@Lossy var direction: JourneyDirection?
	let destination: String?
	let originName: String?
	let missionCode: String?
	let journeyNumber: String?
	let wheelchairAccessible: Bool?
	let bikesAllowed: Bool?
	let aimedTime: Timestamp
	let expectedTime: Timestamp?
	let callStatus: CallStatus
	@Defaulted var canceled: Bool
	@Defaulted var potentiallyCanceled: Bool
	@Defaulted var temporary: Bool
	@Defaulted var relocated: Bool
	@Lossy var onDemand: OnDemand?
	private let tracked: Bool
	let journeyId: String?
	/// Course théorique, livrée seulement si personne ne la suit.
	let journeyRef: String?
	let serviceDate: String?
	let vehicleNumber: String?
	let voitureNumber: String?
	// Départs à proximité seulement.
	let stopAreaRef: String?
	let stopAreaName: String?
	let distance: Double?

	var trackedJourneyId: String? { tracked ? journeyId : nil }
}

nonisolated struct NearbyDepartures: Decodable, Sendable {
	let departures: [Departure]
}

nonisolated extension Departure {
	var isSkipped: Bool { callStatus == .skipped }
	var isRealtime: Bool { !isSkipped && expectedTime != nil }

	var time: Timestamp { isSkipped ? aimedTime : expectedTime ?? aimedTime }

	func timeLabel(_ format: TimeFormat, now: Date) -> TimeText { time.label(isSkipped ? .absolute : format, now: now) }

	var headsign: String { destination ?? stopName }
	var distanceLabel: String? { distance.map(\.distanceLabel) }

	private enum Notice { case canceled, notServed, doubtful, relocated, temporary }

	private var notice: Notice? {
		if isSkipped { return canceled ? .canceled : .notServed }
		if potentiallyCanceled { return .doubtful }
		if temporary { return relocated ? .relocated : .temporary }
		return nil
	}

	func note(onPlatform: Bool = false) -> String? {
		switch notice {
		case .canceled: String(localized: "Course supprimée")
		case .notServed: String(localized: "Arrêt non desservi")
		case .doubtful: String(localized: "Potentiellement supprimée")
		case .relocated where !onPlatform: String(localized: "Arrêt déplacé")
		case .relocated, .temporary: String(localized: "Arrêt provisoire")
		case nil: nil
		}
	}

	var journeyNote: String? {
		switch notice {
		case .notServed, .relocated: nil
		case .canceled, .doubtful, .temporary, nil: note()
		}
	}
}

extension Departure {
	var accent: Color {
		switch notice {
		case .canceled, .notServed: .cancelled
		case .doubtful: .doubtful
		case .relocated, .temporary, nil: callStatus == .unscheduled ? .extraCall : isRealtime ? .onTime : .primary
		}
	}
}

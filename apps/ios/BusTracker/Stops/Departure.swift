import CoreLocation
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

nonisolated extension Endpoint {
	/// Au plus quinze départs atteignables à pied, les plus commodes d'abord.
	static func nearbyDepartures(around position: CLLocationCoordinate2D) -> Endpoint<NearbyDepartures> {
		.init("stops", "nearby", query: [.init("latitude", position.latitude), .init("longitude", position.longitude)])
	}
}

nonisolated extension Departure {
	var isSkipped: Bool { callStatus == .skipped }
	var isRealtime: Bool { !isSkipped && expectedTime != nil }
	fileprivate var isDoubtful: Bool { !isSkipped && potentiallyCanceled }

	var time: Timestamp { isSkipped ? aimedTime : expectedTime ?? aimedTime }

	func timeLabel(_ format: TimeFormat, now: Date) -> TimeText { time.label(isSkipped ? .absolute : format, now: now) }

	var headsign: String { destination ?? stopName }
	var distanceLabel: String? { distance.map(\.distanceLabel) }

	func note(onPlatform: Bool = false) -> String? {
		if isSkipped { return canceled ? String(localized: "Course supprimée") : String(localized: "Arrêt non desservi") }
		if isDoubtful { return String(localized: "Potentiellement supprimée") }
		if temporary { return relocated && !onPlatform ? String(localized: "Arrêt déplacé") : String(localized: "Arrêt provisoire") }
		return nil
	}

	var journeyNote: String? {
		let concernsStopOnly = isSkipped ? !canceled : relocated && !isDoubtful
		return concernsStopOnly ? nil : note()
	}
}

extension Departure {
	var accent: Color {
		if isSkipped { return .cancelled }
		if isDoubtful { return .doubtful }
		if callStatus == .unscheduled { return .extraCall }
		return isRealtime ? .onTime : .primary
	}
}

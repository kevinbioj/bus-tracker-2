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
	let aimedTime: Timestamp
	let expectedTime: Timestamp?
	let callStatus: CallStatus
	@Defaulted var canceled: Bool
	@Defaulted var potentiallyCanceled: Bool
	@Defaulted var temporary: Bool
	@Defaulted var relocated: Bool
	@Lossy var onDemand: OnDemand?
	@Defaulted var realtime: Bool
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

/// Sens d'une course : le 0 puis le 1 du GTFS.
nonisolated enum JourneyDirection: String, Codable, Sendable {
	case outbound = "OUTBOUND"
	case inbound = "INBOUND"

	var rank: Int { self == .outbound ? 0 : 1 }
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

extension Departure {
	var isSkipped: Bool { callStatus == .skipped }
	var isRealtime: Bool { expectedTime != nil || (isSkipped && realtime) }
	/// Heure à annoncer : celle du temps réel, à défaut celle de la fiche horaire.
	var time: Timestamp { expectedTime ?? aimedTime }

	private var isDoubtful: Bool { !isSkipped && potentiallyCanceled }

	var accent: Color {
		if isSkipped { return .cancelled }
		if isDoubtful { return .doubtful }
		if callStatus == .unscheduled { return .extraCall }
		return isRealtime ? .onTime : .primary
	}

	func note(onPlatform: Bool = false) -> String? {
		if isSkipped { return canceled ? "Course supprimée" : "Arrêt non desservi" }
		if isDoubtful { return "Potentiellement supprimée" }
		if temporary { return relocated && !onPlatform ? "Arrêt déplacé" : "Arrêt provisoire" }
		return nil
	}

	var distanceLabel: String? { distance.map(\.distanceLabel) }
}

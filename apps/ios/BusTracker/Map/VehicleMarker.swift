import CoreLocation

nonisolated struct VehicleMarker: Decodable, Identifiable, Sendable {
	struct Position: Decodable, Sendable {
		fileprivate let latitude: Double
		fileprivate let longitude: Double
		let bearing: Double?
		fileprivate let type: PositionSource
	}

	let id: String
	let lineNumber: String?
	let vehicleNumber: String?
	private let color: String?
	private let fillColor: String?
	let position: Position

	var colors: LineColors { .init(fill: fillColor, text: color) }
	var isLocated: Bool { position.latitude != 0 && position.longitude != 0 }

	/// Un ordre d'empilement et un léger décalage propres à la course, mais stables : deux véhicules
	/// calculés au même point restent distincts sans sauter à chaque mise à jour.
	private var hash: UInt32 { id.utf8.reduce(2_166_136_261) { ($0 ^ UInt32($1)) &* 16_777_619 } }
	var rank: Float { Float(hash % 200) }

	var coordinate: CLLocationCoordinate2D {
		var coordinate = CLLocationCoordinate2D(latitude: position.latitude, longitude: position.longitude)
		if position.type == .computed {
			let hash = hash
			coordinate.latitude += (Double(hash & 0xFFFF) / 65_535 * 2 - 1) * 2.5 / 111_111
			coordinate.longitude += (Double(hash >> 16) / 65_535 * 2 - 1) * 2.5 / 75_000
		}
		return coordinate
	}
}

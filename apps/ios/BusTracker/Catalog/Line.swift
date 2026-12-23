import SwiftUI

nonisolated struct Line: Decodable, Identifiable, Equatable, Sendable {
	let id: Int
	/// L'API l'omet pour les lignes livrées avec leur réseau ; `Catalog` le leur rend.
	var networkId: Int?
	let number: String
	let girouetteNumber: String?
	let cartridgeHref: String?
	let color: String?
	let textColor: String?
	let type: VehicleType?
	private let sortOrder: Int?
	private let archivedAt: Timestamp?
	/// Courses affichées sur la carte, et véhicules identifiés parmi elles.
	private let onlineMarkerCount: Int?
	private let onlineVehicleCount: Int?
	@Defaulted var activeMonths: [String]
	let latestServiceDate: String?

	var isActive: Bool { archivedAt.map { $0.date > .now } ?? true }
	func archivedLabel(in timeZone: TimeZone) -> String? {
		isActive ? nil : archivedAt.map { "Archivée le \($0.date.formatted(Date.dayPattern, in: timeZone))" }
	}

	fileprivate func archiveDay(in timeZone: TimeZone) -> String { archivedAt?.date.formatted("yyyy-MM-dd", in: timeZone) ?? "" }

	var markerCount: Int { onlineMarkerCount ?? 0 }
	var vehicleCount: Int { onlineVehicleCount ?? 0 }
	var colors: LineColors { .init(fill: color, text: textColor) }

	var shortNumber: String { girouetteNumber ?? number }
	/// Un numéro de girouette signale un nom propre (« Métro ») : « Ligne Métro » n'aurait pas de sens.
	var label: String { girouetteNumber != nil ? number : "Ligne \(number)" }

	fileprivate func precedes(_ other: Line) -> Bool {
		let (rank, otherRank) = (sortOrder ?? .max, other.sortOrder ?? .max)
		return rank == otherRank ? number.localizedStandardCompare(other.number) == .orderedAscending : rank < otherRank
	}
}

nonisolated extension Sequence<Line> {
	/// L'ordre voulu par le réseau, à défaut celui des numéros.
	func inNetworkOrder() -> [Line] { sorted { $0.precedes($1) } }

	/// Les dernières archivées d'abord ; celles d'un même jour, dans l'ordre du réseau.
	func inArchiveOrder(in timeZone: TimeZone) -> [Line] {
		map { (line: $0, day: $0.archiveDay(in: timeZone)) }
			.sorted { $0.day == $1.day ? $0.line.precedes($1.line) : $0.day > $1.day }
			.map(\.line)
	}
}

nonisolated extension Endpoint {
	static func line(_ id: Int) -> Endpoint<Line> { .init("lines", "\(id)") }
}

/// Pictogramme de la ligne quand le réseau en fournit un, pastille à ses couleurs sinon.
struct LineBadge: View {
	let line: Line?
	var height: CGFloat = 28
	var maxWidth: CGFloat = 88

	var body: some View {
		if let line, let href = line.cartridgeHref {
			RemoteImage(href: href) { pill }
				.frame(maxWidth: maxWidth, alignment: .leading)
				.frame(height: height)
				.fixedSize(horizontal: true, vertical: false)
				.accessibilityLabel(line.label)
		} else {
			pill
		}
	}

	private var pill: some View {
		let colors = line?.colors ?? .init()
		return Text(line?.shortNumber ?? "?")
			.font(.achemine(fixedSize: height * 0.57, bold: true))
			.lineLimit(1)
			.minimumScaleFactor(0.6)
			.padding(.horizontal, 6)
			.frame(minWidth: height * 1.15, maxWidth: maxWidth)
			.frame(height: height)
			.fixedSize(horizontal: true, vertical: false)
			.foregroundStyle(Color(colors.foreground))
			.background(Color(colors.background), in: .rect(cornerRadius: 6))
	}
}

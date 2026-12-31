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
		isActive ? nil : archivedAt.map { String(localized: "Archivée le \($0.date.formatted(Date.dayPattern, in: timeZone))") }
	}

	fileprivate func archiveDay(in timeZone: TimeZone) -> String { archivedAt?.date.formatted(Date.isoDayPattern, in: timeZone) ?? "" }

	var markerCount: Int { onlineMarkerCount ?? 0 }
	var vehicleCount: Int { onlineVehicleCount ?? 0 }
	var colors: LineColors { .init(fill: color, text: textColor) }

	var shortNumber: String { girouetteNumber ?? number }
	/// Un numéro de girouette signale un nom propre (« Métro ») : « Ligne Métro » n'aurait pas de sens.
	var label: String { girouetteNumber != nil ? number : String(localized: "Ligne \(number)") }

	func matches(_ query: String) -> Bool { number.matches(query) }

	func precedes(_ other: Line) -> Bool {
		let (rank, otherRank) = (sortOrder ?? .max, other.sortOrder ?? .max)
		return rank == otherRank ? number.isOrdered(before: other.number) : rank < otherRank
	}
}

nonisolated extension Sequence<Line> {
	func inNetworkOrder() -> [Line] { sorted { $0.precedes($1) } }

	func inArchiveOrder(in timeZone: TimeZone) -> [Line] {
		map { (line: $0, day: $0.archiveDay(in: timeZone)) }
			.sorted { $0.day == $1.day ? $0.line.precedes($1.line) : $0.day > $1.day }
			.map(\.line)
	}
}

nonisolated extension Endpoint {
	static func line(_ id: Int) -> Endpoint<Line> { .init("lines", "\(id)") }
}

nonisolated extension Line {
	/// L'API n'en donne qu'une à la fois.
	static func load(
		_ ids: some Sequence<Int>, with fetch: @escaping @Sendable (Endpoint<Line>) async -> Line?
	) async -> [Int: Line] {
		await withTaskGroup(of: Line?.self) { group in
			for id in Set(ids) { group.addTask { await fetch(.line(id)) } }
			return await group.reduce(into: [:]) { lines, line in if let line { lines[line.id] = line } }
		}
	}
}

extension EnvironmentValues {
	@Entry var isOnLineColor = false
}

/// Mêmes proportions que sur la carte du site (`line-badges.ts`) : 19 de haut, liseré compris, pour un texte de 13.
struct LinePill: View {
	let number: String
	let colors: LineColors
	let label: String
	let height: CGFloat
	let maxWidth: CGFloat
	@Environment(\.isOnLineColor) private var isOnLineColor

	var body: some View {
		let unit = height / 19
		let outline = unit * 0.5
		let shape = RoundedRectangle(cornerRadius: unit * 3 + outline, style: .circular)
		return Text(number)
			.font(.achemine(fixedSize: unit * 13, bold: true))
			.lineLimit(1)
			.minimumScaleFactor(0.5)
			.padding(.horizontal, unit * 3.5 + outline)
			.frame(minWidth: unit * 24 + outline * 2, maxWidth: maxWidth)
			.frame(height: height)
			.fixedSize(horizontal: true, vertical: false)
			.foregroundStyle(Color(colors.foreground))
			.background(Color(colors.background), in: shape.inset(by: outline))
			.background(isOnLineColor ? Color(colors.background) : .white, in: shape)
			.accessibilityLabel(label)
	}
}

extension LinePill {
	init(line: Line?, height: CGFloat, maxWidth: CGFloat) {
		self.init(
			number: line?.shortNumber ?? "?", colors: line?.colors ?? .init(), label: line?.label ?? String(localized: "Ligne inconnue"),
			height: height, maxWidth: maxWidth)
	}
}

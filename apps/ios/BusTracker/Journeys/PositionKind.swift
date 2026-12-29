import SwiftUI

nonisolated enum PositionKind: String, CaseIterable, Sendable, Encodable {
	case gps = "GPS", estimated = "ESTIMATED", scheduled = "SCHEDULED"

	static let symbol = "antenna.radiowaves.left.and.right"

	var label: String {
		switch self {
		case .gps: String(localized: "GPS")
		case .estimated: String(localized: "Estimée")
		case .scheduled: String(localized: "Théorique")
		}
	}

	var title: String {
		switch self {
		case .gps: String(localized: "Position GPS")
		case .estimated: String(localized: "Position estimée")
		case .scheduled: String(localized: "Position théorique")
		}
	}

	var explanation: String {
		switch self {
		case .gps:
			String(localized: "L'opérateur de transport transmet directement la position du véhicule captée à l'aide d'une balise GPS ou d'un odomètre.")
		case .estimated:
			String(localized: "La position est déterminée grâce à la réunion des horaires temps réel et du tracé de la course. La pertinence de la position dépend fortement de la qualité des horaires temps réel ainsi que de la véracité du tracé fourni.")
		case .scheduled:
			String(localized: "Identique à la position estimée mais en l'absence d'horaires temps réel : la position est purement théorique et ne tient pas compte d'une éventuelle avance ou retard de la course.")
		}
	}
}

extension PositionKind: Storable {}

nonisolated extension URLQueryItem {
	static func positionTypes(_ kinds: Set<PositionKind>) -> URLQueryItem {
		.init("positionTypes", kinds.map(\.rawValue).joined(separator: ","))
	}
}

extension PositionKind {
	var tone: Chip.Tone {
		switch self {
		case .gps: .green
		case .estimated: .orange
		case .scheduled: .red
		}
	}
}

extension InfoSheet {
	static var positionHelp: InfoSheet { .init { PositionHelpView() } }
}

private struct PositionHelpView: View {
	var body: some View {
		HalfSheet(title: "Comment est déterminée la position ?") {
			List(PositionKind.allCases, id: \.self) { kind in
				VStack(alignment: .leading, spacing: 8) {
					Chip(symbol: PositionKind.symbol, text: kind.title, tone: kind.tone)
					Text(kind.explanation).font(.achemine(.callout))
				}
				.padding(.vertical, 4)
			}
		}
	}
}

import SwiftUI

struct StopView: View {
	let ref: String
	@Environment(AppModel.self) private var model

	var body: some View {
		let key = model.boardKey(for: ref)
		let direction = key.direction
		let known = model.live.knownBoard(key)
		List {
			header(known, direction)
			switch model.live.boards[key] ?? .loading {
			case .loaded(let board):
				DepartureRows(departures: board.departures, isArrivals: direction == .arrivals, onPlatform: board.stopPoint != nil)
				if board.departures.isEmpty {
					message(direction == .arrivals
						? "Aucune arrivée dans les deux prochaines heures." : "Aucun passage dans les deux prochaines heures.")
				}
			case .unavailable: message("Les prochains passages de cet arrêt sont indisponibles.")
			case .loading: ProgressView().frame(maxWidth: .infinity).listRowSeparator(.hidden)
			}
		}
		.listStyle(.plain)
		.navigationTitle(known?.name ?? "")
		.navigationSubtitle(direction == .arrivals ? "Prochaines arrivées" : "Prochains départs")
	}

	private func message(_ text: String) -> some View { Text(text).font(.subheadline).foregroundStyle(.secondary) }

	@ViewBuilder private func header(_ board: StopBoard?, _ direction: BoardDirection) -> some View {
		let platform = board?.stopPoint?.platformCode
		let code = model.settings.showStopCode ? board?.shared(\.code) : nil
		let alerts = model.live.stopAlerts[ref] ?? []
		let accessible = model.settings.showWheelchair ? board : nil
		// Une ligne vide laisserait un trou sous le titre.
		if platform != nil || code != nil || !alerts.isEmpty || accessible != nil {
			HStack {
				if let platform { PlatformBadge(code: platform) }
				if let code { Text(code).font(.caption.monospaced()) }
				if let accessible { wheelchair(accessible.shared(\.wheelchairBoarding)) }
				AlertsButton(title: "Perturbations à l'arrêt", alerts: alerts)
			}
			.listRowBackground(Color.clear)
			.listRowSeparator(.hidden)
		}
		if board?.stop.arrivals == true {
			Picker("Sens", selection: .init(get: { direction }, set: { model.setDirection($0, for: ref) })) {
				Text("Départs").tag(BoardDirection.departures)
				Text("Arrivées").tag(BoardDirection.arrivals)
			}
			.pickerStyle(.segmented)
			.listRowBackground(Color.clear)
			.listRowSeparator(.hidden)
		}
	}

	private func wheelchair(_ isAccessible: Bool?) -> some View {
		Chip(
			symbol: "figure.roll", text: isAccessible.map { $0 ? "Accessible" : "Non accessible" } ?? "Inconnu",
			tone: .init(availability: isAccessible))
	}
}

import SwiftUI

struct StopView: View {
	let ref: String
	@Environment(AppModel.self) private var model

	var body: some View {
		let key = model.boardKey(for: ref)
		let direction = key.direction
		let known = model.board(ref)
		List {
			header(known, direction)
			switch model.live.boards[key] ?? .loading {
			case .loaded(let board):
				DepartureRows(
					departures: board.departures, stopRef: ref, isArrivals: direction == .arrivals, onPlatform: board.stopPoint != nil)
				if board.departures.isEmpty {
					message(direction == .arrivals
						? "Aucune arrivée dans les deux prochaines heures." : "Aucun passage dans les deux prochaines heures.")
				}
			case .unavailable: message("Les prochains passages de cet arrêt sont indisponibles.")
			case .loading: LoadingRow()
			}
		}
		.listStyle(.plain)
		// Les pastilles sont moins hautes qu'une ligne ordinaire.
		.environment(\.defaultMinListRowHeight, 0)
		.loadingNotes(of: known?.stop.networkIds ?? [])
		.navigationTitle(known?.name ?? "")
		.toolbar {
			ToolbarItem(placement: .principal) {
				let code = model.settings.showStopCode ? known?.code : nil
				NavigationHeading(
					title: Text(known?.name ?? ""),
					subtitle: code.map { Text($0).foregroundStyle(.secondary) },
					isAlone: code == nil
				) {
					if let platform = known?.stopPoint?.platformCode { PlatformBadge(code: platform).fixedSize() }
				}
			}
			// Depuis un quai aussi, c'est sa station qu'on retrouve en favori.
			if let station = known?.stop.ref {
				ToolbarItem(placement: .topBarLeading) {
					let isFavorite = model.isFavorite(stop: station)
					Button(isFavorite ? "Retirer des favoris" : "Mettre en favori", systemImage: isFavorite ? "star.fill" : "star") {
						model.toggleFavorite(stop: station)
					}
					.sensoryFeedback(.selection, trigger: isFavorite)
				}
			}
		}
	}

	private func message(_ text: String) -> some View { EmptyRow(text).font(.achemine(.subheadline)) }

	@ViewBuilder private func header(_ board: StopBoard?, _ direction: BoardDirection) -> some View {
		let alerts = model.live.stopAlerts[ref] ?? []
		let accessible = model.settings.showWheelchair ? board : nil
		let networkIds = board?.stop.networkIds ?? []
		let hasNotes = networkIds.contains { model.catalog.notes[$0]?.isEmpty == false }
		// Une ligne vide laisserait un trou sous le titre.
		if hasNotes || !alerts.isEmpty || accessible != nil {
			FlowLayout(spacing: 8) {
				if let accessible { wheelchair(accessible.shared(\.wheelchairBoarding)) }
				AlertsButton(title: "Perturbations à l'arrêt", alerts: alerts)
				NotesButton(networkIds: networkIds)
			}
			.listRowInsets(.init(top: 2, leading: 16, bottom: 6, trailing: 16))
			.listRowBackground(Color.clear)
			.listRowSeparator(.hidden)
		}
		if board?.stop.arrivals == true {
			Picker("Sens", selection: .init(get: { direction }, set: { model.boardDirections[ref] = $0 })) {
				Text("Départs").tag(BoardDirection.departures)
				Text("Arrivées").tag(BoardDirection.arrivals)
			}
			.pickerStyle(.segmented)
			.listRowInsets(.init(top: 2, leading: 16, bottom: 6, trailing: 16))
			.listRowBackground(Color.clear)
			.listRowSeparator(.hidden)
		}
	}

	private func wheelchair(_ isAccessible: Bool?) -> some View {
		Chip(
			symbol: Symbol.wheelchair, text: isAccessible.map { $0 ? "Accessible" : "Non accessible" } ?? "Inconnu",
			tone: .init(availability: isAccessible))
	}
}

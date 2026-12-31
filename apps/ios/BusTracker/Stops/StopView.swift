import SwiftUI

struct StopView: View {
	let ref: String
	@Environment(AppModel.self) private var model
	@State private var platforms: [StopResult] = []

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
				DataAttribution(networkIds: board.stop.networkIds)
			case .unavailable: message("Les prochains passages de cet arrêt sont indisponibles.")
			case .loading: LoadingRow()
			}
		}
		.listStyle(.plain)
		.environment(\.defaultMinListRowHeight, 0)
		.loadingNotes(of: known?.stop.networkIds ?? [])
		.loadingDataSources(of: known?.stop.networkIds ?? [])
		.task(id: known?.stop.ref) {
			guard let station = known?.stop else { return }
			if let loaded = await retry(every: 30, { await model.loadPlatforms(of: station) }) { platforms = loaded }
		}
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
			if let known {
				ToolbarItem(placement: .topBarLeading) { StopFavoriteButton(board: known, platforms: platforms) }
			}
		}
	}

	private func message(_ text: LocalizedStringKey) -> some View { EmptyRow(text).font(.achemine(.subheadline)) }

	private func header(_ board: StopBoard?, _ direction: BoardDirection) -> some View {
		let alerts = model.live.stopAlerts[ref] ?? []
		let chips = model.settings.showWheelchair ? board.map { [wheelchairChip($0.wheelchairBoarding)] } ?? [] : []
		let networkIds = board?.stop.networkIds ?? []
		let station = board.flatMap { $0.stopPoint != nil && $0.stop.stopPoints.count > 1 ? $0.stop.ref : nil }
		return Group {
			// Une ligne vide laisserait un trou sous le titre.
			if station != nil || model.hasInfo(chips, alerts: alerts, networkIds: networkIds) {
				StopChips(chips: chips, alerts: alerts, networkIds: networkIds, station: station)
			}
			if board?.stop.arrivals == true {
				Picker("Sens", selection: .init(get: { direction }, set: { model.boardDirections[ref] = $0 })) {
					Text("Départs").tag(BoardDirection.departures)
					Text("Arrivées").tag(BoardDirection.arrivals)
				}
				.pickerStyle(.segmented)
			}
		}
		.listRowInsets(.init(top: 2, leading: 16, bottom: 6, trailing: 16))
		.listRowBackground(Color.clear)
		.listRowSeparator(.hidden)
	}

	private func wheelchairChip(_ isAccessible: Bool?) -> FoldingChip {
		let label = isAccessible.map { $0 ? String(localized: "Accessible") : String(localized: "Non accessible") } ?? String(localized: "Inconnu")
		return .init(id: "wheelchair", symbol: Symbol.wheelchair, label: label, tone: .init(availability: isAccessible))
	}
}

private struct StopChips: View {
	let chips: [FoldingChip]
	let alerts: [ServiceAlert]
	let networkIds: [Int]
	let station: String?
	@Environment(AppModel.self) private var model

	var body: some View {
		InfoChips(chips: chips, alertsTitle: "Perturbations à l'arrêt", alerts: alerts, networkIds: networkIds) { _, _ in
			EmptyView()
		} trailing: { isCompact in
			Spacer(minLength: 0)
			if let station {
				let label = String(localized: "Voir la station")
				Button { model.push(.stop(station)) } label: {
					Chip(symbol: "signpost.right.and.left", text: isCompact ? nil : label, shape: .init(.rect(cornerRadius: 8)))
				}
				.buttonStyle(.plain)
				.accessibilityLabel(label)
			}
		}
	}
}

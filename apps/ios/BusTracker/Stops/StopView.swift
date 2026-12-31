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
			if let station = known?.stop { platforms = await model.loadPlatforms(of: station) }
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
		let accessible = model.settings.showWheelchair ? board : nil
		let networkIds = board?.stop.networkIds ?? []
		let hasNotes = !model.catalog.annotated(networkIds).isEmpty
		let station = board.flatMap { $0.stopPoint != nil && $0.stop.stopPoints.count > 1 ? $0.stop.ref : nil }
		return Group {
			// Une ligne vide laisserait un trou sous le titre.
			if hasNotes || !alerts.isEmpty || accessible != nil || station != nil {
				StopChips(accessible: accessible, alerts: alerts, networkIds: networkIds, station: station)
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
}

private struct StopChips: View {
	let accessible: StopBoard?
	let alerts: [ServiceAlert]
	let networkIds: [Int]
	let station: String?
	@Environment(AppModel.self) private var model
	@State private var expanded: String?
	@State private var widths: [Fold: CGFloat] = [:]
	@State private var availableWidth: CGFloat = 0

	private enum Fold: CaseIterable {
		case none, notes, wheelchair, both

		var hidesNotes: Bool { self == .notes || self == .both }
		var hidesWheelchair: Bool { self == .wheelchair || self == .both }
	}

	var body: some View {
		chips(Fold.allCases.first { widths[$0, default: 0] <= availableWidth } ?? .both, isExpanded: expanded != nil)
			.frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)
			.background(alignment: .leading) {
				ZStack {
					ForEach(Fold.allCases.dropLast(), id: \.self) { fold in
						chips(fold, isExpanded: false).fixedSize().onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in
							withAnimation(widths[fold] == nil ? nil : .folding) { widths[fold] = width }
						}
					}
				}
				.hidden()
			}
			.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in
				withAnimation(availableWidth == 0 ? nil : .folding) { availableWidth = width }
			}
			.folding($expanded)
	}

	private func chips(_ fold: Fold, isExpanded: Bool) -> some View {
		let isUnfolded = fold.hidesWheelchair && isExpanded
		return HStack(spacing: 6) {
			if let accessible { wheelchair(accessible.wheelchairBoarding, isFoldable: fold.hidesWheelchair, isFolded: fold.hidesWheelchair && !isExpanded) }
			AlertsButton(title: "Perturbations à l'arrêt", alerts: alerts)
			NotesButton(networkIds: networkIds, isFolded: fold.hidesNotes || isUnfolded)
			Spacer(minLength: 0)
			if let station {
				let label = String(localized: "Voir la station")
				Button { model.push(.stop(station)) } label: {
					Chip(symbol: "signpost.right.and.left", text: isUnfolded ? nil : label, shape: .init(.rect(cornerRadius: 8)))
				}
				.buttonStyle(.plain)
				.accessibilityLabel(label)
			}
		}
	}

	private func wheelchair(_ isAccessible: Bool?, isFoldable: Bool, isFolded: Bool) -> some View {
		let label = isAccessible.map { $0 ? String(localized: "Accessible") : String(localized: "Non accessible") } ?? String(localized: "Inconnu")
		return Button { withAnimation(.folding) { expanded = expanded == nil ? "wheelchair" : nil } } label: {
			Chip(symbol: Symbol.wheelchair, text: isFolded ? nil : label, tone: .init(availability: isAccessible))
		}
		.buttonStyle(.plain)
		.allowsHitTesting(isFoldable)
		.accessibilityLabel(label)
	}
}

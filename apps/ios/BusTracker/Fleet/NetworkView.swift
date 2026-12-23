import SwiftUI

struct NetworkView: View {
	private enum Content: Hashable { case vehicles, lines }
	private enum Sort: Hashable { case number, activity }

	let id: Int
	@Environment(AppModel.self) private var model
	@State private var section: Content?
	@State private var vehicles: [Vehicle]?
	@State private var notes: [NetworkNote] = []
	@State private var showsNotes = false
	@State private var query = ""
	@State private var sort = Sort.number
	@State private var type: VehicleType?
	@State private var operatorId: Int?
	@State private var showsArchived = false

	var body: some View {
		let network = model.catalog.network(id)
		let hasVehicles = network?.hasVehiclesFeature == true
		let current = hasVehicles ? section ?? .vehicles : .lines
		List {
			Section {
				if current == .vehicles { vehicleRows } else { lineRows(network) }
			} header: {
				VStack(alignment: .leading, spacing: 12) {
					HStack(spacing: 12) {
						NetworkLogo(network: network).frame(width: 76, height: 48)
						VStack(alignment: .leading) {
							Text(network?.name ?? "").font(.achemine(.title2, bold: true)).foregroundStyle(Color.primary)
							if let authority = network?.authority { Text(authority).font(.achemine(.subheadline)) }
						}
					}
					if hasVehicles {
						Picker("Données", selection: .init(get: { current }, set: { section = $0 })) {
							Text("Véhicules").tag(Content.vehicles)
							Text("Lignes").tag(Content.lines)
						}
						.pickerStyle(.segmented)
					}
					if current == .vehicles, let vehicles {
						let active = vehicles.filter { !$0.isArchived }
						Text("\(active.count(where: \.isOnline))/\(active.count) véhicules en circulation").font(.achemine(.footnote))
					}
				}
				.textCase(nil)
				.padding(.bottom, 6)
			}
			.listSectionSeparator(.hidden)
		}
		.listStyle(.plain)
		.searchable(text: $query, prompt: current == .vehicles ? "Numéro ou désignation" : "Rechercher une ligne")
		.navigationTitle(network?.name ?? "")
		.navigationBarTitleDisplayMode(.inline)
		.toolbar {
			if !notes.isEmpty { Button("Notes", systemImage: "info.circle") { showsNotes = true } }
			Menu("Options", systemImage: "line.3.horizontal.decrease") {
				if current == .vehicles { vehicleOptions(network) }
				Toggle(current == .vehicles ? "Véhicules archivés" : "Lignes archivées", systemImage: "archivebox", isOn: $showsArchived)
			}
			Button("Voir sur la carte", systemImage: "map") { model.showAlone(networkId: id) }
		}
		.sheet(isPresented: $showsNotes) { NotesView(notes: notes) }
		.refreshable {
			await model.catalog.loadNetwork(id, force: true)
			await loadVehicles()
		}
		.task {
			await model.catalog.loadNetwork(id)
			notes = (await API.fetch(.notes(ofNetwork: id))) ?? []
			await poll(every: 20) { await loadVehicles() }
		}
	}

	private func loadVehicles() async {
		guard model.catalog.network(id)?.hasVehiclesFeature == true else { return }
		if let loaded = await API.fetch(.vehicles(ofNetwork: id)) { vehicles = loaded }
	}

	@ViewBuilder private func vehicleOptions(_ network: Network?) -> some View {
		Picker("Tri", selection: $sort) {
			Label("Numéro", systemImage: "number").tag(Sort.number)
			Label("Activité", systemImage: "clock").tag(Sort.activity)
		}
		let types = Set((vehicles ?? []).map(\.type))
		if types.count > 1 {
			Picker("Type", selection: $type) {
				Text("Tous les types").tag(VehicleType?.none)
				ForEach(VehicleType.allCases.filter(types.contains), id: \.self) { Text($0.label).tag(Optional($0)) }
			}
			.pickerStyle(.menu)
		}
		if let operators = network?.operators, operators.count > 1 {
			Picker("Opérateur", selection: $operatorId) {
				Text("Tous les opérateurs").tag(Int?.none)
				ForEach(operators) { Text($0.name).tag(Optional($0.id)) }
			}
			.pickerStyle(.menu)
		}
	}

	private var filteredVehicles: [Vehicle] {
		let matching = (vehicles ?? []).filter { vehicle in
			vehicle.isArchived == showsArchived && (type == nil || vehicle.type == type)
				&& (operatorId == nil || vehicle.operatorId == operatorId)
				&& "\(vehicle.number) \(vehicle.designation ?? "")".matches(query)
		}
		return matching.sorted { a, b in
			if sort == .activity {
				if a.isOnline != b.isOnline { return a.isOnline }
				let (since, otherSince) = (a.activity.since?.date ?? .distantPast, b.activity.since?.date ?? .distantPast)
				if since != otherSince { return since > otherSince }
			}
			return a.isNumbered(before: b)
		}
	}

	@ViewBuilder private var vehicleRows: some View {
		if vehicles == nil {
			ProgressView().frame(maxWidth: .infinity).listRowSeparator(.hidden)
		} else {
			let vehicles = filteredVehicles
			if vehicles.isEmpty { Text("Aucun véhicule ne correspond à ces critères.").foregroundStyle(.secondary).listRowSeparator(.hidden) }
			ForEach(vehicles) { VehicleRow(vehicle: $0) }
		}
	}

	@ViewBuilder private func lineRows(_ network: Network?) -> some View {
		if let lines = network?.lines {
			let matching = lines.filter { $0.isActive != showsArchived && $0.number.matches(query) }
			let displayed = showsArchived ? matching.inArchiveOrder(in: model.catalog.timeZone(ofNetwork: id)) : matching.inNetworkOrder()
			if displayed.isEmpty { Text("Aucune ligne ne correspond à cette recherche.").foregroundStyle(.secondary).listRowSeparator(.hidden) }
			ForEach(displayed) { LineRow(line: $0) }
		} else {
			ProgressView().frame(maxWidth: .infinity).listRowSeparator(.hidden)
		}
	}
}

private struct VehicleRow: View {
	let vehicle: Vehicle
	@Environment(AppModel.self) private var model

	var body: some View {
		let line = vehicle.isOnline ? model.catalog.line(vehicle.activity.lineId) : nil
		ColoredCard(line: line) {
			HStack(spacing: 10) {
				Image(systemName: vehicle.type.symbol).frame(width: 24)
				Text(vehicle.number).font(.achemine(.title3, bold: true)).lineLimit(1).frame(minWidth: 58, alignment: .leading)
				VStack(alignment: .leading, spacing: 1) {
					if let designation = vehicle.designation { Text(designation).font(.achemine(.subheadline, bold: true)).lineLimit(1) }
					Text(status).font(.achemine(.caption)).lineLimit(1)
				}
				Spacer(minLength: 0)
				if let line { LineBadge(line: line, height: 32, maxWidth: 64) }
				else { Image(systemName: vehicle.isArchived ? "archivebox" : "zzz").foregroundStyle(.secondary) }
			}
		}
		.linked(to: .vehicle(vehicle.id))
		.cardRow()
		.swipeActions(edge: .trailing) {
			if let markerId = vehicle.activity.markerId {
				Button("Localiser", systemImage: "location") { model.showOnMap(.journey(markerId)) }.tint(.branding)
			}
		}
	}

	private var status: String {
		let timeZone = model.catalog.timeZone(ofNetwork: vehicle.networkId)
		if let archived = vehicle.archivedLabel(in: timeZone) { return archived }
		guard let since = vehicle.activity.since else { return vehicle.isOnline ? "En circulation" : "Hors-ligne" }
		if vehicle.isOnline { return "En circulation depuis \(since.time(in: timeZone))" }
		let isOld = since.date.timeIntervalSinceNow < -365 * 86_400
		return "Hors-ligne depuis le \(since.date.formatted(isOld ? Date.dayPattern : "dd/MM 'à' HH:mm", in: timeZone))"
	}
}

private struct NotesView: View {
	let notes: [NetworkNote]
	@Environment(AppModel.self) private var model

	var body: some View {
		HalfSheet(title: "Notes du réseau") {
			List(notes) { note in
				VStack(alignment: .leading, spacing: 6) {
					Text(note.title).font(.achemine(.headline, bold: true))
					if let content = note.content { Text(model.catalog.plainText(content)).font(.achemine(.callout)) }
				}
			}
		}
	}
}

import SwiftUI

struct LiveLinesView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		Group {
			if model.filter?.selectsLines == true { LiveVehiclesList(lines: model.filteredLines) } else { RunningLinesList() }
		}
		.listStyle(.plain)
		.toolbar {
			ToolbarItem(placement: .topBarLeading) {
				Button("Changer de ligne", systemImage: "line.3.horizontal.decrease") {
					model.closeSheet()
					model.tool = .filter
				}
			}
		}
	}
}

private struct RunningLinesList: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		List((model.filteredNetwork?.lines ?? []).filter { $0.markerCount > 0 }.inNetworkOrder()) { line in
			Button { model.showAlone(line) } label: {
				HStack(spacing: 12) {
					LineBadge(line: line, height: 30).frame(minWidth: 56, alignment: .leading)
					Text(line.label).font(.achemine(.subheadline, bold: true))
					Spacer()
					Text("\(line.markerCount)").font(.achemine(.subheadline)).foregroundStyle(.secondary)
				}
				.contentShape(.rect)
			}
			.buttonStyle(.plain)
		}
		.navigationTitle("Lignes en service", subtitle: model.filteredNetwork?.name ?? "")
		// Le nombre de véhicules de chaque ligne arrive avec son réseau.
		.task(id: model.filter?.networkId) {
			guard let networkId = model.filter?.networkId else { return }
			await poll(every: 20) { await model.catalog.loadNetwork(networkId, force: true) }
		}
	}
}

private struct LiveVehiclesList: View {
	private struct Entry: Identifiable {
		let id: String
		let title: String
		let subtitle: String?
		let line: Line
		let vehicleId: Int?
	}

	let lines: [Line]
	@Environment(AppModel.self) private var model
	@State private var entries: [Entry]?

	var body: some View {
		List {
			let alerts = lines.flatMap { model.live.lineAlerts[$0.id] ?? [] }.uniqued(by: \.id)
			if !alerts.isEmpty { AlertsButton(title: "Perturbations sur la ligne", alerts: alerts).listRowSeparator(.hidden) }
			if let entries {
				if entries.isEmpty { EmptyRow("Aucun véhicule identifiable ne circule sur la ligne.").font(.achemine(.subheadline)) }
				ForEach(entries) { entry in
					Button { model.push(.journey(entry.id)) } label: { row(entry, showsLine: lines.count > 1) }
						.buttonStyle(.plain)
						.swipeActions {
							if let vehicleId = entry.vehicleId {
								Button("Historique", systemImage: "clock.arrow.circlepath") { model.push(.vehicle(vehicleId)) }.tint(.branding)
							}
						}
				}
			} else {
				LoadingRow()
			}
		}
		.navigationTitle("Véhicules en ligne", subtitle: lines.count == 1 ? lines[0].label : model.filteredNetwork?.name ?? "")
		.task(id: lines.map(\.id)) {
			entries = nil
			guard !lines.isEmpty else { return }
			await poll(every: 10) { await load() }
		}
	}

	private func row(_ entry: Entry, showsLine: Bool) -> some View {
		HStack(spacing: 12) {
			if showsLine { LineBadge(line: entry.line, height: 28, maxWidth: 60) }
			VStack(alignment: .leading, spacing: 1) {
				Text(entry.title).font(.achemine(.subheadline, bold: true))
				if let subtitle = entry.subtitle { Text(subtitle).font(.achemine(.caption)).foregroundStyle(.secondary).lineLimit(1) }
			}
			Spacer(minLength: 0)
			Image(systemName: Symbol.locate).font(.caption).foregroundStyle(.tertiary)
		}
		.frame(minHeight: 40)
		.contentShape(.rect)
	}

	private func load() async {
		let timeZone = model.catalog.timeZone(ofNetwork: model.filter?.networkId)
		var loaded: [Entry] = []
		for line in lines {
			// Les trains se suivent par leur course, le reste par son véhicule.
			loaded += line.type == .rail ? await trains(on: line, timeZone) : await vehicles(on: line, timeZone)
		}
		entries = loaded.uniqued(by: \.id)
	}

	private func trains(on line: Line, _ timeZone: TimeZone) async -> [Entry] {
		let trains = (await API.fetch(.onlineJourneys(ofLine: line.id, kinds: model.settings.positionKinds))) ?? []
		return trains.map { train in
			let next = train.monitoredStop.map { " · \($0) à \(train.departureTime.time(in: timeZone))" } ?? ""
			return .init(id: train.id, title: train.number ?? "Train", subtitle: "→ \(train.destination ?? "—")\(next)", line: line, vehicleId: nil)
		}
	}

	private func vehicles(on line: Line, _ timeZone: TimeZone) async -> [Entry] {
		let vehicles = (await API.fetch(.onlineVehicles(ofLine: line.id))) ?? []
		return vehicles.filter(\.isOnline).sorted { $0.number.isOrdered(before: $1.number) }.compactMap { vehicle in
			vehicle.activity.markerId.map { markerId in
				let since = "depuis \(vehicle.activity.since.time(in: timeZone))"
				return .init(
					id: markerId, title: "n°\(vehicle.number)",
					subtitle: [vehicle.designation, since].compactMap { $0 }.joined(separator: " · "), line: line, vehicleId: vehicle.id)
			}
		}
	}
}

private nonisolated struct OnlineJourney: Decodable, Sendable {
	let id: String
	let number: String?
	let monitoredStop: String?
	let destination: String?
	let departureTime: Timestamp?
}

private nonisolated extension Endpoint {
	static func onlineJourneys(ofLine id: Int, kinds: Set<PositionKind>) -> Endpoint<[OnlineJourney]> {
		.init("lines", "\(id)", "online-journeys", query: [.positionTypes(kinds)])
	}

	static func onlineVehicles(ofLine id: Int) -> Endpoint<[Vehicle]> { .init("lines", "\(id)", "online-vehicles") }
}

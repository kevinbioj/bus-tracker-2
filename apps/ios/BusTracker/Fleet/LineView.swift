import SwiftUI

struct LineView: View {
	let id: Int
	@Environment(AppModel.self) private var model
	@State private var line: Line?
	@State private var date: String?
	@State private var assignments: LineAssignments?

	/// Le jour choisi, à défaut le dernier où la ligne a circulé.
	private var shownDate: String? { date ?? line.map { $0.latestServiceDate ?? CalendarLabel.today } }

	var body: some View {
		let network = model.catalog.network(line?.networkId)
		List {
			if let line {
				Section {
					ColoredCard(line: line) {
						HStack(spacing: 14) {
							LineBadge(line: line, height: 44, maxWidth: 110)
							VStack(alignment: .leading) {
								Text(line.label).font(.title3.bold())
								Text(network?.name ?? "").font(.subheadline)
							}
						}
					}
					.cardRow()
					if line.isActive {
						ActionButton(title: "Voir sur la carte", symbol: "map") { model.showAlone(line) }.cardRow()
					}
				}
				Section {
					ForEach(assignments?.vehicles ?? []) { assignment in
						NavigationLink(value: Route.vehicle(assignment.id)) { row(assignment, model.catalog.timeZone(ofNetwork: line.networkId)) }
					}
					if let assignments, assignments.vehicles.isEmpty {
						Text("Aucun véhicule n'a été observé sur cette ligne à cette date.").foregroundStyle(.secondary).listRowSeparator(.hidden)
					}
				} header: {
					DayStrip(months: line.activeMonths, activeDays: assignments?.activeDays ?? [], selection: .init(get: { shownDate ?? "" }, set: { date = $0 }))
				}
			}
		}
		.listStyle(.plain)
		.overlay { if line == nil { ProgressView() } }
		.navigationTitle(line?.label ?? "")
		.navigationBarTitleDisplayMode(.inline)
		.toolbar { ToolbarItem(placement: .topBarLeading) { ShareLink(item: SiteLink.line(id)) } }
		.task {
			guard let loaded = await API.fetch(.line(id)) else { return }
			line = loaded
			if let networkId = loaded.networkId { model.catalog.ensureNetworks([networkId]) }
		}
		.task(id: shownDate) {
			guard let shownDate else { return }
			await poll(every: 20) {
				if let loaded = await API.fetch(.assignments(ofLine: id, date: shownDate)) { assignments = loaded }
			}
		}
	}

	private func row(_ assignment: LineAssignments.Assignment, _ timeZone: TimeZone) -> some View {
		HStack(spacing: 12) {
			Text(assignment.number).font(.headline.monospacedDigit()).frame(minWidth: 58, alignment: .leading)
			VStack(alignment: .leading, spacing: 1) {
				if let designation = assignment.designation { Text(designation).font(.subheadline).lineLimit(1) }
				Text(assignment.activities.map { range in
					let start = range.startedAt.time(in: timeZone)
					return range.endedAt.map { "\(start) → \($0.time(in: timeZone))" } ?? "depuis \(start)"
				}.joined(separator: ", "))
				.font(.caption.monospacedDigit()).foregroundStyle(.secondary)
			}
		}
	}
}

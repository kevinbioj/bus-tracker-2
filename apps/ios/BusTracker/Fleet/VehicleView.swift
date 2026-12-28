import MapKit
import SwiftUI

struct VehicleView: View {
	let id: Int
	@Environment(AppModel.self) private var model
	@State private var vehicle: Vehicle?
	/// Mois ou jour choisi. Rien : le dernier où le véhicule a circulé.
	@State private var month: String?
	@State private var date: String?
	@State private var timeline: VehicleTimeline?
	@State private var day: VehicleDay?

	private var network: Network? { model.catalog.network(vehicle?.networkId) }
	private var timeZone: TimeZone { model.catalog.timeZone(ofNetwork: vehicle?.networkId) }
	private var activityLevel: Network.ActivityLevel { network?.activityLevel ?? .line }

	private var period: Period? {
		guard let vehicle, let lastMonth = vehicle.activeMonths.last else { return nil }
		return activityLevel == .line ? .month(month ?? lastMonth) : .day(date)
	}

	private enum Period: Hashable { case month(String), day(String?) }

	var body: some View {
		List {
			if let vehicle {
				Section { header(vehicle) }.listRowSeparator(.hidden)
				if let position = vehicle.activity.position, let markerId = vehicle.activity.markerId {
					Section { live(position, markerId: markerId) }.cardRow()
				}
				switch period {
				case .month(let month): monthActivities(vehicle, month)
				case .day: dayActivities(vehicle)
				case nil: EmptyRow("Ce véhicule n'a aucune activité enregistrée.")
				}
				Section { DataAttribution(networkIds: [vehicle.networkId]) }
			}
		}
		.listStyle(.plain)
		.listSectionSpacing(0)
		.environment(\.defaultMinListRowHeight, 0)
		.overlay { if vehicle == nil { ProgressView() } }
		.loadingDataSources(of: vehicle.map { [$0.networkId] } ?? [])
		.navigationTitle(vehicle.map(title) ?? "", subtitle: network?.name ?? "")
		.navigationBarTitleDisplayMode(.inline)
		.refreshable {
			await loadVehicle()
			await loadActivities()
		}
		.task { await poll(every: Fleet.refreshInterval) { await loadVehicle() } }
		.task(id: period) { await poll(every: Fleet.refreshInterval) { await loadActivities() } }
	}

	private func title(_ vehicle: Vehicle) -> String {
		Vehicle.title(number: vehicle.number, type: vehicle.type, line: model.catalog.line(vehicle.activity.lineId))
	}

	private func loadVehicle() async {
		guard let loaded = await API.fetch(.vehicle(id)) else { return }
		await model.catalog.loadNetwork(loaded.networkId)
		vehicle = loaded
	}

	private func loadActivities() async {
		switch period {
		case .month(let month):
			guard let loaded = await API.fetch(.activities(ofVehicle: id, month: month)) else { return }
			timeline = loaded
			model.catalog.ensureLines(loaded.timeline.flatMap { $0.activities.map(\.lineId) })
		case .day(let date):
			guard let loaded = await API.fetch(.day(ofVehicle: id, date: date)) else { return }
			day = loaded
			model.catalog.ensureLines(loaded.journeys.map(\.lineId) + loaded.lineActivities.map(\.lineId))
		case nil: break
		}
	}

	private func header(_ vehicle: Vehicle) -> some View {
		HStack(spacing: 12) {
			Image(systemName: vehicle.type.symbol)
				.font(.title2).frame(width: 48, height: 48).background(Color(.secondarySystemFill), in: .rect(cornerRadius: 12))
			VStack(alignment: .leading, spacing: 2) {
				Text(vehicle.designation ?? vehicle.type.label).font(.achemine(.headline, bold: true))
				if let name = vehicle.operator?.name { Text("Opéré par \(name)").font(.achemine(.subheadline)).foregroundStyle(.secondary) }
				if let archived = vehicle.archivedLabel(in: timeZone) {
					Text(archived).font(.achemine(.subheadline)).foregroundStyle(.secondary)
				}
			}
			Spacer(minLength: 0)
			if let tcId = vehicle.tcId, let url = URL(string: "https://tc-infos.fr/vehicule/\(tcId)") {
				Link(destination: url) { Image("TCInfos").resizable().scaledToFit().frame(width: 40, height: 40) }
					.buttonStyle(.plain)
					.accessibilityLabel("Voir sur TC-Infos")
			}
		}
	}

	private func live(_ position: Vehicle.Activity.Position, markerId: String) -> some View {
		let colors = model.catalog.line(vehicle?.activity.lineId)?.colors ?? .init()
		return Button { model.showOnMap(.journey(markerId)) } label: {
			LivePreview(coordinate: position.coordinate).overlay {
				Circle()
					.fill(Color(colors.background))
					.stroke(Color(colors.foreground), lineWidth: 3)
					.frame(width: 18, height: 18)
			}
			.allowsHitTesting(false)
			.frame(height: 120)
			.clipShape(.rect(cornerRadius: 14))
			.overlay(alignment: .topLeading) {
				Label("Voir en direct", systemImage: "record.circle")
					.font(.achemine(.footnote, bold: true)).padding(.horizontal, 10).padding(.vertical, 6).glassEffect().padding(8)
			}
			// La carte ignore les touchers : sans forme propre, seule l'étiquette répondrait.
			.contentShape(.rect(cornerRadius: 14))
		}
		.buttonStyle(.plain)
	}

	// MARK: Par mois

	@ViewBuilder private func monthActivities(_ vehicle: Vehicle, _ shownMonth: String) -> some View {
		Section {
			// Le jour en marge plutôt qu'en titre : un mois tient en deux écrans.
			ForEach(timeline?.timeline ?? []) { day in
				ForEach(Array(day.activities.enumerated()), id: \.element) { index, activity in
					HStack(spacing: 10) {
						VStack(spacing: 0) {
							Text(CalendarLabel.weekday(day.date)).font(.achemine(.caption2)).foregroundStyle(.secondary)
							Text(CalendarLabel.dayNumber(day.date)).font(.achemine(.headline, bold: true))
						}
						.frame(width: 34)
						.opacity(index == 0 ? 1 : 0)
						.accessibilityHidden(index > 0)
						LineActivityCard(activity: activity, timeZone: timeZone)
					}
					.cardRow(gap: index == day.activities.count - 1 ? 6 : 3)
				}
			}
		} header: {
			MonthPicker(months: vehicle.activeMonths, selection: .init(get: { shownMonth }, set: { month = $0 }))
		}
	}

	// MARK: Par jour

	@ViewBuilder private func dayActivities(_ vehicle: Vehicle) -> some View {
		Section {
			if let day {
				ForEach(day.journeys) { journey in
					JourneyActivityCard(journey: journey, timeZone: timeZone, hasDetails: activityLevel == .journeyCalls && journey.hasCalls)
						.cardRow(gap: 4)
				}
				if day.journeys.isEmpty {
					ForEach(day.lineActivities, id: \.self) { LineActivityCard(activity: $0, timeZone: timeZone).cardRow(gap: 4) }
				}
				if day.journeys.isEmpty, day.lineActivities.isEmpty {
					EmptyRow("Aucune activité n'a été enregistrée ce jour.")
				}
			}
		} header: {
			DayStrip(months: vehicle.activeMonths, activeDays: day?.activeDays ?? [], selection: .init(get: { date ?? day?.date ?? "" }, set: { date = $0 }))
		}
	}
}

/// Les environs d'un point, sans interaction. Le `Map` de SwiftUI imposerait à la barre d'onglets son propre style,
/// et la police du système avec.
private struct LivePreview: UIViewRepresentable {
	let coordinate: CLLocationCoordinate2D

	func makeUIView(context _: Context) -> MKMapView {
		let map = MKMapView()
		map.isUserInteractionEnabled = false
		return map
	}

	func updateUIView(_ map: MKMapView, context _: Context) {
		map.setRegion(.init(center: coordinate, latitudinalMeters: 1500, longitudinalMeters: 1500), animated: false)
	}
}

import SwiftUI

struct ScheduledJourney: Hashable {
	let stopRef: String
	let departure: Departure
	fileprivate let date: JourneyDate

	/// Rien si l'API ne désigne pas la course.
	init?(_ departure: Departure, from stopRef: String) {
		guard let date = JourneyDate(departure.journeyRef, on: departure.serviceDate) else { return nil }
		self.stopRef = stopRef
		self.departure = departure
		self.date = date
	}

	static func == (left: Self, right: Self) -> Bool {
		left.stopRef == right.stopRef && left.date == right.date && left.departure.aimedTime == right.departure.aimedTime
	}

	func hash(into hasher: inout Hasher) {
		hasher.combine(stopRef)
		hasher.combine(date)
	}
}

struct ScheduledJourneyView: View {
	let journey: ScheduledJourney
	@Environment(AppModel.self) private var model
	@State private var loaded = Remote<JourneyCalls>.loading
	@State private var alerts: [ServiceAlert] = []
	@State private var hasScrolled = false

	var body: some View {
		let departure = model.departure(of: journey)
		let line = model.catalog.line(departure.lineId)
		let networkIds = line?.networkId.map { [$0] } ?? []
		VStack(spacing: 0) {
			VStack(alignment: .leading, spacing: 12) {
				ScheduledLamps(departure: departure, scheduled: loaded.value, alerts: alerts, networkIds: networkIds)
				if let line {
					ActionButton(title: "Voir la ligne", symbol: "point.topleft.down.to.point.bottomright.curvepath") { model.showAlone(line) }
				}
			}
			.padding(.horizontal, 16)
			.padding(.top, 8)
			.padding(.bottom, 12)
			.contentShape(.rect)
			// Toujours là, même vide : une liste qui surgit en pleine transition efface le titre jusqu'à la fin de celle-ci.
			list(loaded.value ?? .init(), departure, line: line, networkIds: networkIds)
				.overlay {
					switch loaded {
					case .loading: ProgressView()
					case .loaded: EmptyView()
					case .unavailable:
						ContentUnavailableView(
							"Desserte indisponible", systemImage: "list.bullet", description: Text("Les arrêts de cette course ne sont pas connus."))
					}
				}
		}
		.loadingNotes(of: networkIds)
		.loadingDataSources(of: networkIds)
		.navigationTitle(departure.headsign)
		.girouetteToolbar(true)
		.toolbar {
			// D'un seul tenant : à part, le logo n'apparaît qu'une fois l'écran en place, et le titre s'efface en l'attendant.
			ToolbarItem(placement: .principal) {
				JourneyBar(network: model.catalog.network(line?.networkId), hasGirouette: true) {
					heading(departure).foregroundStyle(.white).environment(\.colorScheme, .dark)
				}
			}
		}
		.task(id: departure.girouetteEndpoint?.url) {
			await model.loadGirouette(of: journey, from: departure.girouetteEndpoint)
		}
		.task(id: departure.lineId) {
			guard let lineId = departure.lineId else { return }
			let endpoint = journey.date.alerts(lineId: lineId, direction: departure.direction)
			await poll(every: 30) {
				if let found = await API.fetch(endpoint), !Task.isCancelled { alerts = found.items }
			}
		}
		.task {
			let endpoint = journey.date.scheduledCalls(from: journey.stopRef)
			await poll(every: loaded.value == nil ? 10 : 15) {
				let found = await API.fetch(endpoint)
				if Task.isCancelled { return }
				loaded.receive(found.flatMap { $0.calls.isEmpty ? nil : $0.recalling(loaded.value) })
			}
		}
	}

	private func heading(_ departure: Departure) -> some View {
		let mission = departure.missionCode.map { Text(AttributedString($0, attributes: .init().font(.headline.monospaced().bold()))) }
		let identity = mission ?? departure.journeyNumber.map { Text($0) }
		let note = departure.journeyNote.map { Text($0).foregroundStyle(departure.accent) }
		return NavigationHeading(title: identity ?? note ?? Text(verbatim: ""), subtitle: identity == nil ? nil : note) {
			if model.settings.showVoitureNumber, let number = departure.voitureNumber { VoitureChip(number: number) }
		}
	}

	private func list(_ journey: JourneyCalls, _ departure: Departure, line: Line?, networkIds: [Int]) -> some View {
		let boardingOrder = departure.order(in: journey.calls)
		let calls = journey.announced(by: departure, boardingOrder: boardingOrder)
		return ScrollViewReader { reader in
			ScrollView {
				CallRows(
					calls: calls, isAdded: journey.isAdded, isJourneyCanceled: departure.canceled, boardingOrder: boardingOrder, line: line,
					networkIds: networkIds)
			}
			.onScrollPhaseChange { _, phase in if phase == .interacting { hasScrolled = true } }
			// La feuille change encore de hauteur en s'ouvrant : l'arrêt reste en tête tant qu'on n'a pas fait défiler la liste.
			.onScrollGeometryChange(for: CGFloat.self, of: \.containerSize.height) { _, _ in
				if !hasScrolled, let boardingOrder { reader.scrollTo(boardingOrder, anchor: .top) }
			}
			.onChange(of: boardingOrder) { _, order in if !hasScrolled, let order { reader.scrollTo(order, anchor: .top) } }
			.fadingTop()
		}
	}
}

extension AppModel {
	func departure(of journey: ScheduledJourney) -> Departure {
		let known = (board(journey.stopRef)?.departures ?? []) + (live.nearby.value ?? [])
		return known.first { ScheduledJourney($0, from: journey.stopRef) == journey } ?? journey.departure
	}
}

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
	@State private var hasScrolled = false

	private var departure: Departure {
		let known = (model.board(journey.stopRef)?.departures ?? []) + (model.live.nearby.value ?? [])
		return known.first { ScheduledJourney($0, from: journey.stopRef) == journey } ?? journey.departure
	}

	var body: some View {
		let departure = departure
		let line = model.catalog.line(departure.lineId)
		let networkIds = line?.networkId.map { [$0] } ?? []
		VStack(spacing: 0) {
			// Tient la liste sous la barre, et non derrière : pendant la transition, la barre n'a pas encore de fond.
			Color.clear.frame(height: 1)
			// Toujours là, même vide : une liste qui surgit en pleine transition efface le titre jusqu'à la fin de celle-ci.
			list(loaded.value ?? .init(), departure, line: line, networkIds: networkIds)
		}
		.overlay {
			switch loaded {
			case .loading: ProgressView()
			case .loaded: EmptyView()
			case .unavailable:
				ContentUnavailableView(
					"Desserte indisponible", systemImage: "list.bullet", description: Text("Les arrêts de cette course ne sont pas connus."))
			}
		}
		.loadingDataSources(of: networkIds)
		.navigationTitle(departure.headsign)
		.toolbar {
			// D'un seul tenant : à part, le pictogramme n'apparaît qu'une fois l'écran en place, et le titre s'efface en l'attendant.
			ToolbarItem(placement: .principal) {
				let subtitle = subtitle(departure)
				HStack(spacing: 12) {
					BarLineBadge(line: line, height: 28, maxWidth: 64)
					NavigationHeading(
						title: Text(departure.headsign), subtitle: subtitle, isAlone: subtitle == nil, alignment: .leading) {}
				}
				.frame(maxWidth: .infinity, alignment: .leading)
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

	private func subtitle(_ departure: Departure) -> Text? {
		if let note = departure.journeyNote { return Text(note).foregroundStyle(departure.accent) }
		let mission = departure.missionCode.map { Text($0).font(.caption.monospaced()) }
		return (mission ?? departure.journeyNumber.map { Text($0) })?.foregroundStyle(.secondary)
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

/// Le verre de la barre délave les couleurs d'une vue, pas celles d'une image : la pastille y est dessinée d'avance.
/// `drawingGroup`, plus simple, rogne le bas du pictogramme.
private struct BarLineBadge: View {
	let line: Line?
	let height: CGFloat
	let maxWidth: CGFloat
	@Environment(\.displayScale) private var displayScale

	var body: some View {
		if line?.cartridgeHref == nil, let pill {
			Image(uiImage: pill).accessibilityLabel(line?.label ?? String(localized: "Ligne inconnue"))
		} else {
			LineBadge(line: line, height: height, maxWidth: maxWidth)
		}
	}

	private var pill: UIImage? { LinePill(line: line, height: height, maxWidth: maxWidth).rasterized(scale: displayScale) }
}

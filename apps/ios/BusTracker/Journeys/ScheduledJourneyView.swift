import SwiftUI

/// Course que personne ne suit, telle qu'annoncée à un arrêt.
struct ScheduledJourney: Hashable {
	/// Station ou quai où elle a été trouvée, qui dit au serveur à quelle source la demander.
	let stopRef: String
	let departure: Departure

	/// L'annonce change avec le temps réel, la course reste la même.
	static func == (left: Self, right: Self) -> Bool { left.stopRef == right.stopRef && left.departure.isSameJourney(as: right.departure) }

	func hash(into hasher: inout Hasher) {
		hasher.combine(stopRef)
		hasher.combine(departure.journeyRef)
	}
}

extension Departure {
	fileprivate func isSameJourney(as other: Departure) -> Bool {
		journeyRef == other.journeyRef && serviceDate == other.serviceDate && aimedTime == other.aimedTime
	}
}

/// Desserte d'une course sans véhicule, ouverte sur l'arrêt d'où l'on vient : les précédents se découvrent en remontant.
struct ScheduledJourneyView: View {
	let journey: ScheduledJourney
	@Environment(AppModel.self) private var model
	@State private var loaded = Remote<JourneyCalls>.loading
	@State private var hasScrolled = false

	/// Le tableau, toujours rafraîchi derrière cet écran, en sait plus que le passage touché, tant qu'il y figure.
	private var departure: Departure {
		let known = (model.board(journey.stopRef)?.departures ?? []) + (model.live.nearby.value ?? [])
		return known.first { $0.isSameJourney(as: journey.departure) } ?? journey.departure
	}

	var body: some View {
		let departure = departure
		let line = model.catalog.line(departure.lineId)
		let networkIds = line?.networkId.map { [$0] } ?? []
		VStack(spacing: 0) {
			// Tient la liste sous la barre, et non derrière : pendant la transition, la barre n'a pas encore de fond.
			Color.clear.frame(height: 1)
			// Toujours là, même vide : une liste qui surgit en pleine transition efface le titre jusqu'à la fin de celle-ci.
			list(
				loaded.value ?? .init(), departure, color: line.map { Color($0.colors.background) } ?? .secondary, networkIds: networkIds)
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
			guard let endpoint = departure.scheduledCalls(from: journey.stopRef) else { return loaded = .unavailable }
			while !Task.isCancelled {
				let found = await API.fetch(endpoint)
				if Task.isCancelled { return }
				loaded.receive(found.flatMap { $0.calls.isEmpty ? nil : $0.recalling(loaded.value) })
				try? await Task.sleep(for: .seconds(loaded.value == nil ? 10 : 15))
			}
		}
	}

	private func subtitle(_ departure: Departure) -> Text? {
		if let note = departure.note() { return Text(note).foregroundStyle(departure.accent) }
		let mission = departure.missionCode.map { Text($0).font(.caption.monospaced()) }
		return (mission ?? departure.journeyNumber.map { Text($0) })?.foregroundStyle(.secondary)
	}

	private func list(_ journey: JourneyCalls, _ departure: Departure, color: Color, networkIds: [Int]) -> some View {
		let boardingOrder = departure.order(in: journey.calls)
		let calls = journey.announced(by: departure, boardingOrder: boardingOrder)
		let boardingIndex = calls.firstIndex { $0.stopOrder == boardingOrder } ?? 0
		return ScrollViewReader { reader in
			ScrollView {
				VStack(spacing: 0) {
					TimelineView(.periodic(from: .now, by: 5)) { timeline in
						// Tous composés d'emblée : la liste s'ouvre au milieu, dont la hauteur doit être connue.
						VStack(spacing: 0) {
							ForEach(Array(calls.enumerated()), id: \.element.stopOrder) { index, call in
								let isPast = call.departure.best.hasPassed(at: timeline.date)
								CallRow(
									state: .init(
										call: call, isAdded: journey.isAdded, isCurrent: index == 0, isLast: index == calls.count - 1,
										isBoarding: call.stopOrder == boardingOrder, isPast: isPast || index < boardingIndex, now: timeline.date),
									// Le temps restant avant un arrêt déjà desservi ne voudrait rien dire.
									isFirst: index == 0, hasPrevious: index > 0, color: color, format: isPast ? .absolute : model.settings.timeFormat,
									fade: .init(index: index, next: boardingIndex))
									.id(call.stopOrder)
							}
						}
					}
					.padding(.bottom, 8)
					if !calls.isEmpty { DataAttribution(networkIds: networkIds) }
				}
				.padding(.horizontal, 16)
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
			Image(uiImage: pill).accessibilityLabel(line?.label ?? "Ligne inconnue")
		} else {
			LineBadge(line: line, height: height, maxWidth: maxWidth)
		}
	}

	private var pill: UIImage? {
		let renderer = ImageRenderer(content: LinePill(line: line, height: height, maxWidth: maxWidth))
		renderer.scale = displayScale
		return renderer.uiImage
	}
}

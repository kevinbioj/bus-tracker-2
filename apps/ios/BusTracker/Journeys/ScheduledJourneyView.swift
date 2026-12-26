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
		Group {
			switch loaded {
			case .loading: ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
			case .loaded(let journey): list(journey, departure, color: line.map { Color($0.colors.background) } ?? .secondary)
			case .unavailable:
				ContentUnavailableView(
					"Desserte indisponible", systemImage: "list.bullet", description: Text("Les arrêts de cette course ne sont pas connus."))
			}
		}
		.navigationTitle(departure.destination ?? departure.stopName)
		.toolbar {
			// Aplatie en image : le verre de la barre délave les couleurs d'une vue, pas celles d'une image.
			ToolbarItem(placement: .topBarLeading) { LineBadge(line: line, height: 28, maxWidth: 64).drawingGroup() }
				.sharedBackgroundVisibility(.hidden)
			ToolbarItem(placement: .principal) {
				let subtitle = subtitle(departure)
				NavigationHeading(
					title: Text(departure.destination ?? departure.stopName), subtitle: subtitle, isAlone: subtitle == nil, alignment: .leading) {}
					.frame(maxWidth: .infinity, alignment: .leading)
			}
		}
		.task {
			guard let endpoint = departure.scheduledCalls(from: journey.stopRef) else { return loaded = .unavailable }
			// L'horaire théorique ne change pas : une réponse suffit.
			while !Task.isCancelled, loaded.value == nil {
				let found = await API.fetch(endpoint)
				guard !Task.isCancelled else { return }
				loaded.receive(found.flatMap { $0.calls.isEmpty ? nil : $0 })
				if loaded.value == nil { try? await Task.sleep(for: .seconds(10)) }
			}
		}
	}

	private func subtitle(_ departure: Departure) -> Text? {
		if let note = departure.note() { return Text(note).foregroundStyle(departure.accent) }
		return (departure.missionCode ?? departure.journeyNumber).map { Text($0).foregroundStyle(.secondary) }
	}

	private func list(_ journey: JourneyCalls, _ departure: Departure, color: Color) -> some View {
		let boardingOrder = departure.order(in: journey.calls)
		let calls = journey.calls.map { announced($0, by: departure, boardingOrder: boardingOrder) }
		return ScrollViewReader { reader in
			ScrollView {
				TimelineView(.periodic(from: .now, by: 5)) { timeline in
					// Tous composés d'emblée : la liste s'ouvre au milieu, dont la hauteur doit être connue.
					VStack(spacing: 0) {
						ForEach(Array(calls.enumerated()), id: \.element.stopOrder) { index, call in
							let isPast = call.departure.best.date < timeline.date.addingTimeInterval(-60)
							Button { model.push(.stop(call.stopRef)) } label: {
								CallRow(
									state: .init(
										call: call, isAdded: journey.isAdded, isCurrent: index == 0, isLast: index == calls.count - 1,
										isBoarding: call.stopOrder == boardingOrder, now: timeline.date),
									// Le temps restant avant un arrêt déjà desservi ne voudrait rien dire.
									hasPrevious: index > 0, color: color, format: isPast ? .absolute : model.settings.timeFormat,
									showsCode: model.settings.showStopCode)
							}
							.buttonStyle(.plain)
							.opacity(call.stopOrder < boardingOrder ?? 0 ? 0.5 : 1)
							.id(call.stopOrder)
						}
					}
				}
				.padding(.horizontal, 16)
				.padding(.bottom, 8)
			}
			.onScrollPhaseChange { _, phase in if phase == .interacting { hasScrolled = true } }
			// La feuille change encore de hauteur en s'ouvrant : l'arrêt reste en tête tant qu'on n'a pas fait défiler la liste.
			.onScrollGeometryChange(for: CGFloat.self, of: \.containerSize.height) { _, _ in
				if !hasScrolled, let boardingOrder { reader.scrollTo(boardingOrder, anchor: .top) }
			}
			.onAppear { if !hasScrolled, let boardingOrder { reader.scrollTo(boardingOrder, anchor: .top) } }
		}
	}

	/// Le retard connu à l'arrêt y vaut pour les suivants, pas pour ceux d'avant.
	private func announced(_ call: Call, by departure: Departure, boardingOrder: Int?) -> Call {
		if departure.canceled || (departure.isSkipped && call.stopOrder == boardingOrder) { return call.skipped }
		guard let delay = departure.delay, call.stopOrder >= boardingOrder ?? 0 else { return call }
		return call.delayed(by: delay)
	}
}

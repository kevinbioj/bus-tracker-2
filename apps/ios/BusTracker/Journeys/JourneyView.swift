import SwiftUI

/// Fiche d'un véhicule : la pop-up de la version web, avec la place d'afficher toute la desserte. Sa girouette
/// est posée par la feuille, au-dessus de la barre de navigation.
struct JourneyView: View {
	let id: String
	@Environment(AppModel.self) private var model
	@State private var explainsPosition = false

	var body: some View {
		let state = model.live.journeys[id] ?? .init()
		let hasGirouette = state.showsGirouette
		Group {
			switch state.details {
			case .loading: ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
			case .loaded(let journey): content(journey, state)
			case .unavailable:
				ContentUnavailableView(
					"Entrée introuvable", systemImage: "bus",
					description: Text("Cette course n'est plus d'actualité."))
			}
		}
		.navigationTitle(title(state.details.value))
		.toolbarBackground(Color.girouettePane, for: .navigationBar)
		.toolbarBackgroundVisibility(hasGirouette ? .visible : .automatic, for: .navigationBar)
		.toolbarColorScheme(hasGirouette ? .dark : nil, for: .navigationBar)
		.toolbar {
			ToolbarItem(placement: .principal) {
				let subtitle = subtitle(state.details.value)
				VStack(spacing: 0) {
					Text(title(state.details.value)).font(.headline)
					if !subtitle.isEmpty { Text(subtitle).font(.caption).opacity(0.7) }
				}
				.lineLimit(1)
				.foregroundStyle(hasGirouette ? .white : Color.primary)
			}
			ToolbarItem(placement: .topBarLeading) { ShareLink(item: SiteLink.journey(id)) }
		}
	}

	private func title(_ journey: Journey?) -> String {
		guard let journey else { return "" }
		let line = model.catalog.line(journey.lineId)
		if let vehicle = journey.vehicle {
			// La SNCF ne type pas ses véhicules : c'est alors la ligne qui dit qu'il s'agit d'un train.
			let isTrain = vehicle.type == .rail || line?.type == .rail
			return Vehicle.title(number: vehicle.number, isTrain: isTrain)
		}
		return line?.label ?? journey.headsign
	}

	/// Le modèle du véhicule, puis ce qui identifie son service.
	private func subtitle(_ journey: Journey?) -> String {
		[
			journey?.vehicle?.designation, journey?.missionCode,
			model.settings.showVoitureNumber ? journey?.voitureNumber.map { "voiture \($0)" } : nil,
		].compactMap { $0 }.joined(separator: " · ")
	}

	private func content(_ journey: Journey, _ state: LiveData.JourneyState) -> some View {
		let line = model.catalog.line(journey.lineId)
		return ScrollView {
			VStack(alignment: .leading, spacing: 12) {
				VehicleLamps(journey: journey, alerts: state.alerts) { explainsPosition = true }.padding(.horizontal, 16)
				actions(journey, line: line)
				if !journey.calls.isEmpty {
					CallsList(
						journey: journey, hasLeftOrigin: journey.hasLeftOrigin(along: state.path),
						color: line.map { Color($0.colors.background) } ?? .secondary)
						.padding(.horizontal, 16)
				}
			}
			.padding(.top, 12)
			.padding(.bottom, 8)
		}
		.sheet(isPresented: $explainsPosition) { PositionHelpView() }
	}

	private func actions(_ journey: Journey, line: Line?) -> some View {
		let isFollowing = model.sheet.isFollowing
		return HStack(spacing: 8) {
			ActionButton(title: isFollowing ? "Suivi" : "Suivre", symbol: isFollowing ? "location.viewfinder" : "scope", isOn: isFollowing) {
				model.toggleFollow()
			}
			if let line {
				ActionButton(title: "Filtrer", symbol: "line.3.horizontal.decrease") { model.setFilter(line) }
			}
			if let vehicleId = journey.vehicle?.id {
				ActionButton(title: "Historique", symbol: "clock.arrow.circlepath") { model.push(.vehicle(vehicleId)) }
			}
		}
		.padding(.horizontal, 16)
	}
}

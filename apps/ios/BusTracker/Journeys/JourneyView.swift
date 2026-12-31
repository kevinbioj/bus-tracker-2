import SwiftUI

struct JourneyView: View {
	let id: String
	@Environment(AppModel.self) private var model
	@State private var shownVehicle: Journey.Vehicle?
	/// Véhicule dont l'historique s'ouvrira une fois la feuille refermée : changer d'onglet plus tôt fermerait la fiche sous elle.
	@State private var historyVehicleId: Int?

	var body: some View {
		let state = model.live.journeys[id] ?? .init()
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
		.navigationTitle(String(title(state.details.value).characters))
		.journeyToolbar(network: model.catalog.network(state.details.value?.networkId), hasGirouette: model.hasGirouette(.journey(id))) {
			heading(state.details.value)
		}
	}

	private func heading(_ journey: Journey?) -> some View {
		let subtitle = subtitle(journey)
		// Désactivé, le bouton griserait le titre.
		let vehicle = journey?.vehicle.flatMap { $0.id == nil ? nil : $0 }
		return Button { shownVehicle = vehicle } label: {
			NavigationHeading(
				title: Text(title(journey)), subtitle: subtitle.characters.isEmpty ? nil : Text(subtitle).foregroundStyle(Color.primary.opacity(0.7))
			) {
				VoitureChip(number: journey?.voitureNumber)
			}
			.contentShape(.rect)
		}
		.buttonStyle(.plain)
		.allowsHitTesting(vehicle != nil)
		.accessibilityRemoveTraits(vehicle == nil ? .isButton : [])
		.accessibilityHint(vehicle == nil ? "" : "Affiche les informations du véhicule")
	}

	private func title(_ journey: Journey?) -> AttributedString {
		guard let vehicle = journey?.vehicle else { return mission(journey, font: .headline.monospaced().bold()) }
		return .init(vehicle.title(on: model.catalog.line(journey?.lineId)))
	}

	private func subtitle(_ journey: Journey?) -> AttributedString {
		guard let vehicle = journey?.vehicle else { return .init() }
		let mission = mission(journey, font: .caption.monospaced())
		guard let designation = vehicle.designation else { return mission }
		return .init(designation) + .init(mission.characters.isEmpty ? "" : " · ") + mission
	}

	private func mission(_ journey: Journey?, font: Font) -> AttributedString {
		.init(journey?.missionCode ?? "", attributes: .init().font(font))
	}

	private func content(_ journey: Journey, _ state: LiveData.JourneyState) -> some View {
		let line = model.catalog.line(journey.lineId)
		let scheduled = model.schedule(of: journey)
		return JourneyLayout {
			VehicleLamps(journey: journey, scheduled: scheduled, alerts: state.alerts)
			actions(line: line)
		} content: {
			if journey.calls.isEmpty {
				Spacer(minLength: 0)
				DataAttribution(networkIds: [journey.networkId]).padding(.horizontal, 16)
			} else {
				CallsList(journey: journey, path: state.path, line: line, scheduled: scheduled)
					// Le véhicule enchaîne les courses sous le même identifiant : à chacune sa desserte.
					.id(journey.date)
			}
		}
		.loadingNotes(of: [journey.networkId])
		.loadingDataSources(of: [journey.networkId])
		.appSheet(item: $shownVehicle, onDismiss: openHistory) { touched in
			let vehicle = journey.vehicle ?? touched
			JourneyVehicleView(title: vehicle.title(on: line), vehicle: vehicle) {
				historyVehicleId = vehicle.id
				shownVehicle = nil
			}
		}
	}

	private func openHistory() {
		guard let id = historyVehicleId else { return }
		historyVehicleId = nil
		model.showData(.vehicle(id))
	}

	private func actions(line: Line?) -> some View {
		let isFollowing = model.sheet.isFollowing
		return HStack(spacing: 8) {
			ActionButton(title: isFollowing ? "Suivi" : "Suivre", symbol: isFollowing ? "location.viewfinder" : "scope", isOn: isFollowing) {
				model.toggleFollow()
			}
			if let line { ShowLineButton(line: line) }
		}
	}
}

import SwiftUI

struct JourneyView: View {
	let id: String
	@Environment(AppModel.self) private var model
	@Environment(\.colorScheme) private var colorScheme
	@State private var shownVehicle: Journey.Vehicle?
	/// Véhicule dont l'historique s'ouvrira une fois la feuille refermée : changer d'onglet plus tôt fermerait la fiche sous elle.
	@State private var historyVehicleId: Int?

	var body: some View {
		let state = model.live.journeys[id] ?? .init()
		let hasGirouette = model.hasGirouette(id)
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
		.girouetteToolbar(hasGirouette)
		.toolbar {
			// D'un seul tenant et toujours de la même taille : en pleine transition, la barre attend sinon la fin pour montrer
			// ce que la course, une fois chargée, y ajoute.
			ToolbarItem(placement: .principal) {
				let subtitle = subtitle(state.details.value)
				let color = hasGirouette ? Color.white : .primary
				let isRoot = model.sheet.path.isEmpty
				BarLayout(offset: isRoot ? max(Self.barButtonWidth, model.sheetTrailingInset) / 2 : 0) {
					ZStack {
						if let network = model.catalog.network(state.details.value?.networkId) {
							networkButton(network).environment(\.colorScheme, hasGirouette ? .dark : colorScheme)
						}
					}
					// Désactivé, le bouton griserait le titre.
					let vehicle = state.details.value?.vehicle.flatMap { $0.id == nil ? nil : $0 }
					Button { shownVehicle = vehicle } label: {
						NavigationHeading(
							title: Text(title(state.details.value)),
							subtitle: subtitle.characters.isEmpty ? nil : Text(subtitle).foregroundStyle(color.opacity(0.7))
						) {
							if model.settings.showVoitureNumber, let number = state.details.value?.voitureNumber { VoitureChip(number: number) }
						}
						.foregroundStyle(color)
						.contentShape(.rect)
					}
					.buttonStyle(.plain)
					.allowsHitTesting(vehicle != nil)
					.accessibilityRemoveTraits(vehicle == nil ? .isButton : [])
					.accessibilityHint(vehicle == nil ? "" : "Affiche les informations du véhicule")
				}
			}
		}
	}

	private static let barButtonWidth: CGFloat = 56

	private func networkButton(_ network: Network) -> some View {
		Button { model.showAlone(networkId: network.id) } label: {
			if network.logoHref != nil {
				NetworkLogo(network: network).frame(width: 76, height: 32, alignment: .leading)
			} else {
				Text(network.name).font(.achemine(.caption, bold: true)).lineLimit(2).frame(maxWidth: 76, alignment: .leading)
			}
		}
		.buttonStyle(.plain)
		.accessibilityHint("Affiche tout le réseau sur la carte")
	}

	private func title(_ journey: Journey?) -> AttributedString {
		guard let vehicle = journey?.vehicle else { return mission(journey, font: .headline.monospaced().bold()) }
		return .init(Vehicle.title(number: vehicle.number, type: vehicle.type, line: model.catalog.line(journey?.lineId)))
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
		// L'en-tête est hors de la vue défilante, et pas seulement par-dessus : le tirer redimensionne la feuille.
		return VStack(spacing: 0) {
			VStack(alignment: .leading, spacing: 12) {
				VehicleLamps(journey: journey, alerts: state.alerts).padding(.horizontal, 16)
				actions(journey, line: line)
			}
			.padding(.vertical, 12)
			.contentShape(.rect)
			if journey.calls.isEmpty {
				Spacer(minLength: 0)
				DataAttribution(networkIds: [journey.networkId]).padding(.horizontal, 16)
			} else {
				CallsList(journey: journey, path: state.path, line: line)
					// Le véhicule enchaîne les courses sous le même identifiant : à chacune sa desserte.
					.id(journey.date)
			}
		}
		.loadingDataSources(of: [journey.networkId])
		.appSheet(item: $shownVehicle, onDismiss: openHistory) { touched in
			let vehicle = journey.vehicle ?? touched
			JourneyVehicleView(title: Vehicle.title(number: vehicle.number, type: vehicle.type, line: line), vehicle: vehicle) {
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

	private func actions(_ journey: Journey, line: Line?) -> some View {
		let isFollowing = model.sheet.isFollowing
		return HStack(spacing: 8) {
			ActionButton(title: isFollowing ? "Suivi" : "Suivre", symbol: isFollowing ? "location.viewfinder" : "scope", isOn: isFollowing) {
				model.toggleFollow()
			}
			if let line {
				ActionButton(title: "Voir la ligne", symbol: "point.topleft.down.to.point.bottomright.curvepath") { model.showAlone(line) }
			}
		}
		.padding(.horizontal, 16)
	}
}

/// `offset` : écart entre le milieu de la barre et celui de la place offerte, que décale le bouton de fermeture.
private struct BarLayout: Layout {
	let offset: CGFloat
	private let spacing: CGFloat = 10

	func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache _: inout ()) -> CGSize {
		.init(width: proposal.replacingUnspecifiedDimensions(by: .init(width: 1000, height: 44)).width, height: 44)
	}

	func placeSubviews(in bounds: CGRect, proposal _: ProposedViewSize, subviews: Subviews, cache _: inout ()) {
		let logo = subviews[0].sizeThatFits(.unspecified)
		subviews[0].place(at: .init(x: bounds.minX, y: bounds.midY), anchor: .leading, proposal: .unspecified)
		let start = bounds.minX + (logo.width > 0 ? logo.width + spacing : 0)
		let available = ProposedViewSize(width: max(0, bounds.maxX - start), height: bounds.height)
		let width = min(subviews[1].sizeThatFits(available).width, bounds.maxX - start)
		let x = min(max(start, bounds.midX + offset - width / 2), bounds.maxX - width)
		subviews[1].place(at: .init(x: x, y: bounds.midY), anchor: .leading, proposal: .init(width: width, height: bounds.height))
	}
}

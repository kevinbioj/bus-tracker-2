import SwiftUI

/// Fiche d'un véhicule : la pop-up de la version web, avec la place d'afficher toute la desserte.
struct JourneyView: View {
	let id: String
	@Environment(AppModel.self) private var model
	@Environment(\.colorScheme) private var colorScheme
	@State private var explainsPosition = false
	@State private var showsVehicle = false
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
							// La barre noire de la girouette appelle le logo pour fond sombre, même en apparence claire.
							networkButton(network).environment(\.colorScheme, hasGirouette ? .dark : colorScheme)
						}
					}
					// Sans identifiant, le véhicule n'est pas suivi : rien de plus à en dire. Désactivé, le bouton griserait le titre.
					let hasVehicle = state.details.value?.vehicle?.id != nil
					Button { showsVehicle = hasVehicle } label: {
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
					.allowsHitTesting(hasVehicle)
					.accessibilityRemoveTraits(hasVehicle ? [] : .isButton)
					.accessibilityHint(hasVehicle ? "Affiche les informations du véhicule" : "")
				}
			}
		}
	}

	/// Place d'un bouton de la barre, marge comprise.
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

	/// Sans véhicule connu, ce qui identifie son service : la girouette dit déjà la ligne et la destination.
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
				VehicleLamps(journey: journey, alerts: state.alerts) { explainsPosition = true }.padding(.horizontal, 16)
				actions(journey, line: line)
			}
			.padding(.vertical, 12)
			.contentShape(.rect)
			if journey.calls.isEmpty {
				Spacer(minLength: 0)
				DataAttribution(networkIds: [journey.networkId]).padding(.horizontal, 16)
			} else {
				CallsList(
					journey: journey, path: state.path,
					color: line.map { Color($0.colors.background) } ?? .secondary)
					// Le véhicule enchaîne les courses sous le même identifiant : à chacune sa desserte.
					.id(journey.date)
			}
		}
		.loadingDataSources(of: [journey.networkId])
		.sheet(isPresented: $explainsPosition) { PositionHelpView() }
		.sheet(isPresented: $showsVehicle, onDismiss: openHistory) {
			if let vehicle = journey.vehicle {
				JourneyVehicleView(title: String(title(journey).characters), vehicle: vehicle) {
					historyVehicleId = vehicle.id
					showsVehicle = false
				}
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

/// Logo à gauche et titre au centre de la barre, ou au plus près quand le logo l'en empêche. `offset` est l'écart entre ce
/// centre et celui de la place offerte, que le bouton de fermeture décale quand rien ne lui répond de l'autre côté.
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

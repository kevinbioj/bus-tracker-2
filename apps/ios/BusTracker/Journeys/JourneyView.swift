import SwiftUI

/// Fiche d'un véhicule : la pop-up de la version web, avec la place d'afficher toute la desserte. Sa girouette
/// est posée par la feuille, au-dessus de la barre de navigation.
struct JourneyView: View {
	let id: String
	@Environment(AppModel.self) private var model
	@Environment(\.colorScheme) private var colorScheme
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
		.navigationTitle(String(title(state.details.value).characters))
		.toolbarBackground(Color.girouettePane, for: .navigationBar)
		.toolbarBackgroundVisibility(hasGirouette ? .visible : .automatic, for: .navigationBar)
		.toolbarColorScheme(hasGirouette ? .dark : nil, for: .navigationBar)
		.toolbar {
			ToolbarItem(placement: .principal) {
				let subtitle = subtitle(state.details.value)
				VStack(spacing: 0) {
					Text(title(state.details.value)).font(.achemine(.headline, bold: true))
					if !subtitle.characters.isEmpty { Text(subtitle).font(.achemine(.caption)).opacity(0.7) }
				}
				.lineLimit(1)
				.foregroundStyle(hasGirouette ? .white : Color.primary)
			}
			if let network = model.catalog.network(state.details.value?.networkId) {
				ToolbarItem(placement: .topBarLeading) {
					// La barre noire de la girouette appelle le logo pour fond sombre, même en apparence claire.
					networkButton(network).environment(\.colorScheme, hasGirouette ? .dark : colorScheme)
				}
				.sharedBackgroundVisibility(.hidden)
			}
		}
	}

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
		guard let vehicle = journey?.vehicle else { return service(journey, codeFont: .headline.monospaced().bold()) }
		// La SNCF ne type pas ses véhicules : c'est alors la ligne qui dit qu'il s'agit d'un train.
		let isTrain = vehicle.type == .rail || model.catalog.line(journey?.lineId)?.type == .rail
		return .init(Vehicle.title(number: vehicle.number, isTrain: isTrain))
	}

	/// Le modèle du véhicule, puis ce qui identifie son service.
	private func subtitle(_ journey: Journey?) -> AttributedString {
		guard let vehicle = journey?.vehicle else { return .init() }
		let service = service(journey, codeFont: .caption.monospaced())
		guard let designation = vehicle.designation else { return service }
		return .init(designation) + .init(service.characters.isEmpty ? "" : " · ") + service
	}

	private func service(_ journey: Journey?, codeFont: Font) -> AttributedString {
		var service = AttributedString()
		func append(_ code: String, prefix: String = "") {
			if !service.characters.isEmpty { service += .init(" · ") }
			service += .init(prefix)
			service += .init(code, attributes: .init().font(codeFont))
		}
		if let code = journey?.missionCode { append(code) }
		if model.settings.showVoitureNumber, let number = journey?.voitureNumber { append(number, prefix: "voiture ") }
		return service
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
				ActionButton(title: "Voir la ligne", symbol: "point.topleft.down.to.point.bottomright.curvepath") { model.setFilter(line) }
			}
		}
		.padding(.horizontal, 16)
	}
}

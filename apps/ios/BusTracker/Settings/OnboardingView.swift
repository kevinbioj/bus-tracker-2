import SwiftUI

/// Mini-tuto du premier lancement : l'app se découvre d'elle-même, il ne dit que ce qu'on risque de mal comprendre.
struct OnboardingView: View {
	private enum Page: CaseIterable { case welcome, positions, sources, help }

	@Environment(AppModel.self) private var model
	@State private var page = Page.welcome

	var body: some View {
		VStack(spacing: 0) {
			HStack {
				Spacer()
				Button("Passer") { model.finishOnboarding() }
					.opacity(isLast ? 0 : 1)
					.disabled(isLast)
			}
			.padding(.horizontal, 24)
			.padding(.top, 20)
			TabView(selection: $page) {
				ForEach(Page.allCases, id: \.self) { page in
					ScrollView {
						content(page).padding(.horizontal, 28).padding(.vertical, 16).frame(maxWidth: .infinity, alignment: .leading)
					}
					.scrollBounceBehavior(.basedOnSize)
					.tag(page)
				}
			}
			.tabViewStyle(.page(indexDisplayMode: .never))
			HStack(spacing: 8) {
				ForEach(Page.allCases, id: \.self) { page in
					Circle().fill(page == self.page ? Color.branding : Color(.tertiaryLabel)).frame(width: 8, height: 8)
				}
			}
			.padding(.vertical, 16)
			.accessibilityHidden(true)
			Button(action: advance) {
				Text(isLast ? "C'est parti !" : "Suivant")
					.font(.achemine(.headline, bold: true)).frame(maxWidth: .infinity, minHeight: 34)
			}
			.buttonStyle(.glassProminent)
			.tint(.branding)
			.padding(.horizontal, 20)
			.padding(.bottom, 8)
		}
		.presentationDetents([.large])
		.sensoryFeedback(.selection, trigger: page)
	}

	private var isLast: Bool { page == Page.allCases.last }

	private func advance() {
		let pages = Page.allCases
		guard let index = pages.firstIndex(of: page), index + 1 < pages.count else { return model.finishOnboarding() }
		withAnimation { page = pages[index + 1] }
	}

	/// Le gras de Markdown ne suivrait pas à coup sûr la police de l'app.
	private func strong(_ text: String) -> Text { Text(text).font(.achemine(.body, bold: true)) }

	@ViewBuilder
	private func content(_ page: Page) -> some View {
		switch page {
		case .welcome:
			VStack(spacing: 18) {
				Image("Logo").resizable().frame(width: 112, height: 112).clipShape(.rect(cornerRadius: 26)).accessibilityHidden(true)
				Text("Bienvenue sur Bus Tracker !").font(.achemine(.title, bold: true)).accessibilityAddTraits(.isHeader)
				Text("Vos trains, bus, tramways, métros et bateaux, en direct sur la carte.")
				Text("Touchez un véhicule pour voir sa destination et ses prochains arrêts. Zoomez, puis touchez un arrêt pour voir ses prochains passages.")
				Text("Avant de vous lancer, voici quelques points à connaître.").foregroundStyle(.secondary)
			}
			.multilineTextAlignment(.center)
			.fixedSize(horizontal: false, vertical: true)
			.frame(maxWidth: .infinity)
			.padding(.top, 48)
		case .positions:
			OnboardingPage(symbol: PositionKind.symbol, title: "Une position peut être approximative") {
				Text("Quand un véhicule ne transmet pas sa position, elle est calculée. \(strong("C'est valable aussi pour les trains")) : celui que vous voyez sur la carte n'est pas forcément à cet endroit précis.")
				VStack(alignment: .leading, spacing: 14) {
					ForEach(PositionKind.allCases, id: \.self) { kind in
						VStack(alignment: .leading, spacing: 6) {
							Chip(symbol: PositionKind.symbol, text: kind.title, tone: kind.tone)
							Text(kind.summary).font(.achemine(.callout))
						}
						.accessibilityElement(children: .combine)
					}
				}
				.padding(16)
				.frame(maxWidth: .infinity, alignment: .leading)
				.background(Color(.secondarySystemFill), in: .rect(cornerRadius: 20))
				Text("Pour savoir à quoi vous fier, touchez un véhicule : sa fiche porte l'une de ces pastilles.")
				Text("Vous préférez vous passer des approximations ? Masquez-les dans \(strong("Réglages")), à la rubrique \(strong("Véhicules à afficher")).")
			}
		case .sources:
			OnboardingPage(symbol: "server.rack", title: "Les données viennent des opérateurs") {
				Text("Positions, horaires, destinations : Bus Tracker affiche ce que publient les opérateurs de transport.")
				Text("Un véhicule absent ou mal placé, un horaire farfelu ? Bien souvent, l'erreur provient de la source et non de l'appli.")
				Text("\(strong("Mauvaises données à la source, mauvais résultat à l'écran")) : l'application ne peut pas faire mieux que ce qu'elle reçoit.")
			}
		case .help:
			OnboardingPage(symbol: "bubble.left.and.bubble.right.fill", title: "Besoin d'aide ?") {
				Text("Une question, un bug, une idée ? Rejoignez-nous sur Discord.")
				Link(destination: Site.discord) {
					Text("Rejoindre le Discord").font(.achemine(.headline, bold: true)).frame(maxWidth: .infinity, minHeight: 34)
				}
				.buttonStyle(.bordered)
				.buttonBorderShape(.capsule)
				Text("Le lien et cette présentation restent accessibles dans \(strong("Réglages")), à la page \(strong("À propos")).")
				Text("Et hors de France ?").font(.achemine(.title2, bold: true)).accessibilityAddTraits(.isHeader).padding(.top, 14)
				Text("Bus Tracker couvre aussi d'autres pays, masqués au départ. Activez ceux qui vous intéressent dans \(strong("Réglages")), à la ligne \(strong("Pays à afficher")).")
			}
		}
	}
}

private struct OnboardingPage<Content: View>: View {
	let symbol: String
	let title: String
	@ViewBuilder let content: Content

	var body: some View {
		VStack(alignment: .leading, spacing: 18) {
			Image(systemName: symbol).font(.system(size: 40, weight: .semibold)).foregroundStyle(Color.branding).accessibilityHidden(true)
			Text(title).font(.achemine(.title, bold: true)).accessibilityAddTraits(.isHeader)
			content
		}
		.fixedSize(horizontal: false, vertical: true)
	}
}

extension PositionKind {
	fileprivate var summary: String {
		switch self {
		case .gps: "Transmise par le véhicule."
		case .estimated: "Approximation calculée avec les horaires temps réel."
		case .scheduled: "Approximation calculée avec les horaires prévus, sans tenir compte des retards."
		}
	}
}

import SwiftUI

struct AlertsButton<Content: View>: View {
	let title: String
	let alerts: [ServiceAlert]
	@ViewBuilder let label: Content
	@State private var isPresented = false

	var body: some View {
		if !alerts.isEmpty {
			Button { isPresented = true } label: { label }
				.buttonStyle(.plain)
				.accessibilityLabel("Info trafic (\(alerts.count))")
				.sheet(isPresented: $isPresented) { AlertsView(title: title, alerts: alerts) }
		}
	}
}

extension AlertsButton where Content == Chip {
	init(title: String, alerts: [ServiceAlert]) {
		self.init(title: title, alerts: alerts) {
			Chip(symbol: ServiceAlert.symbol, text: "Info trafic (\(alerts.count))", tone: .amber)
		}
	}
}

private struct AlertImage: View {
	let href: String
	let label: String?

	var body: some View {
		RemoteImage(href: href) { phase in
			switch phase {
			case .loaded(let image):
				Image(uiImage: image).resizable().scaledToFit()
					// Un pixel par point au plus, comme sur le site : agrandie, une petite image serait floue.
					.frame(maxWidth: image.size.width * image.scale)
					.clipShape(.rect(cornerRadius: 6))
					.accessibilityLabel(label ?? "Illustration")
			case .failed: Text("Image indisponible").font(.achemine(.caption)).foregroundStyle(.secondary)
			case .loading: ProgressView().frame(maxWidth: .infinity, minHeight: 120)
			}
		}
	}
}

private struct AlertsView: View {
	let title: String
	let alerts: [ServiceAlert]
	@State private var expanded: Set<String> = []

	var body: some View {
		HalfSheet(title: title) {
			List(alerts) { alert in
				DisclosureGroup(isExpanded: $expanded.contains(alert.id)) {
					Group {
						if let description = alert.description.localized, description != alert.header.localized {
							Text(description.plainText).font(.achemine(.callout))
						}
						if let href = alert.imageHref { AlertImage(href: href, label: alert.imageAlternativeText.localized) }
						if let href = alert.url.localized, let url = URL(string: href), url.scheme?.hasPrefix("http") == true {
							Link("En savoir plus", destination: url)
						}
					}
					// Un filet ne sépare que deux alertes, pas les éléments d'une même alerte.
					.listRowSeparator(.hidden, edges: .top)
				} label: {
					VStack(alignment: .leading, spacing: 5) {
						HStack {
							Chip(text: effect(alert).label, tone: effect(alert).tone)
							if let period = alert.period.flatMap(label) { Text(period).font(.achemine(.caption)).foregroundStyle(.secondary) }
						}
						Text(alert.header.localized ?? effect(alert).label).font(.achemine(.subheadline, bold: true)).foregroundStyle(Color.primary)
					}
				}
			}
		}
		.onAppear { if alerts.count == 1 { expanded = [alerts[0].id] } }
	}

	private func effect(_ alert: ServiceAlert) -> (label: String, tone: Chip.Tone) {
		switch alert.effect {
		case .noService: ("Service interrompu", .red)
		case .reducedService: ("Service réduit", .orange)
		case .significantDelays: ("Retards importants", .orange)
		case .detour: ("Déviation", .orange)
		case .stopMoved: ("Arrêt déplacé", .amber)
		case .modifiedService: ("Service modifié", .amber)
		case .additionalService: ("Service renforcé", .sky)
		case .accessibilityIssue: ("Accessibilité", .sky)
		case .noEffect: ("Information", .neutral)
		case nil: ("Perturbation", .neutral)
		}
	}

	private func label(_ period: ServiceAlert.Period) -> String? {
		let (start, end) = (period.start?.date, period.end?.date)
		return switch (start, end) {
		case (let start?, let end?): "Du \(start.formatted(Date.dayPattern)) au \(end.formatted(Date.dayPattern))"
		case (let start?, nil): "\(start > .now ? "À partir du" : "Depuis le") \(start.formatted(Date.dayPattern))"
		case (nil, let end?): "Jusqu'au \(end.formatted(Date.dayPattern))"
		case (nil, nil): nil
		}
	}
}

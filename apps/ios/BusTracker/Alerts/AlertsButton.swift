import SwiftUI

/// L'écran qui le montre présente la feuille avec `presentingInfoSheets`.
struct AlertsButton<Content: View>: View {
	let title: String
	let alerts: [ServiceAlert]
	@ViewBuilder let label: Content
	@Environment(\.infoSheet) private var infoSheet

	var body: some View {
		if !alerts.isEmpty {
			Button { infoSheet.wrappedValue = .alerts(title: title, alerts) } label: { label }
				.buttonStyle(.plain)
				.accessibilityLabel("Info trafic (\(alerts.count))")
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

struct AlertsView: View {
	let title: String
	let alerts: [ServiceAlert]
	@State private var expanded: Set<String>

	init(title: String, alerts: [ServiceAlert]) {
		self.title = title
		self.alerts = alerts
		_expanded = State(initialValue: alerts.count == 1 ? [alerts[0].id] : [])
	}

	var body: some View {
		HalfSheet(title: title) {
			List(alerts) { alert in
				let isExpanded = expanded.contains(alert.id)
				// Un `DisclosureGroup` décalerait vers la droite ce qu'il déplie.
				Button { withAnimation { $expanded.contains(alert.id).wrappedValue.toggle() } } label: { heading(alert, isExpanded: isExpanded) }
					.buttonStyle(.plain)
					.accessibilityValue(isExpanded ? "Développé" : "Réduit")
					// Constantes : la liste n'appliquerait un changement qu'une fois l'animation d'ouverture finie.
					.listRowInsets(.vertical, 8)
				if isExpanded {
					// Un filet ne sépare que deux alertes, pas les éléments d'une même alerte.
					details(alert).listRowInsets(.top, 0).listRowSeparator(.hidden, edges: .top)
				}
			}
			.environment(\.defaultMinListRowHeight, 0)
		}
	}

	private func heading(_ alert: ServiceAlert, isExpanded: Bool) -> some View {
		HStack(spacing: 12) {
			VStack(alignment: .leading, spacing: 5) {
				HStack {
					Chip(text: effect(alert).label, tone: effect(alert).tone)
					if let period = alert.period.flatMap(label) { Text(period).font(.achemine(.caption)).foregroundStyle(.secondary) }
				}
				Text(alert.header.localized ?? effect(alert).label).font(.achemine(.subheadline, bold: true)).foregroundStyle(Color.primary)
			}
			.frame(maxWidth: .infinity, alignment: .leading)
			Image(systemName: "chevron.right")
				.font(.footnote.weight(.semibold))
				.foregroundStyle(Color.accentColor)
				.rotationEffect(.degrees(isExpanded ? 90 : 0))
				.accessibilityHidden(true)
		}
		.contentShape(.rect)
	}

	@ViewBuilder private func details(_ alert: ServiceAlert) -> some View {
		let description = alert.description.localized.flatMap { $0 == alert.header.localized ? nil : $0 }
		let url = alert.url.localized.flatMap(URL.init(string:)).flatMap { $0.scheme?.hasPrefix("http") == true ? $0 : nil }
		if description != nil || alert.imageHref != nil || url != nil {
			// Une seule ligne de liste : les marges de plusieurs écarteraient trop ces éléments.
			VStack(alignment: .leading, spacing: 12) {
				if let description { Text(description.plainText).font(.achemine(.callout)) }
				if let href = alert.imageHref { AlertImage(href: href, label: alert.imageAlternativeText.localized) }
				// Sans ce style, toucher n'importe où dans la ligne ouvrirait le lien.
				if let url { Link("En savoir plus", destination: url).buttonStyle(.borderless) }
			}
		}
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

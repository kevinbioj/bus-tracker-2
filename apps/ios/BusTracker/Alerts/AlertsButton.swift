import SwiftUI

struct AlertsButton: View {
	let title: LocalizedStringKey
	let alerts: [ServiceAlert]
	@Environment(\.infoSheet) private var infoSheet

	var body: some View {
		if !alerts.isEmpty {
			Button { infoSheet.wrappedValue = .init { AlertsView(title: title, alerts: alerts) } } label: {
				HStack(spacing: 3) {
					Image(systemName: ServiceAlert.symbol).font(.system(size: 12, weight: .semibold))
					Text("\(alerts.count)").font(.achemine(.footnote, bold: true))
				}
				.fixedSize()
				.chip(.amber, isStretched: true, padding: 8)
			}
			.buttonStyle(.plain)
			.accessibilityLabel("Info trafic (\(alerts.count))")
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
					.frame(maxWidth: image.size.width * image.scale)
					.clipShape(.rect(cornerRadius: 6))
					.accessibilityLabel(label ?? String(localized: "Illustration"))
			case .unavailable: Text("Image indisponible").font(.achemine(.caption)).foregroundStyle(.secondary)
			case .loading: ProgressView().frame(maxWidth: .infinity, minHeight: 120)
			}
		}
	}
}

private struct AlertsView: View {
	let title: LocalizedStringKey
	let alerts: [ServiceAlert]
	@State private var expanded: Set<String>

	init(title: LocalizedStringKey, alerts: [ServiceAlert]) {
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
		case .noService: (String(localized: "Service interrompu"), .red)
		case .reducedService: (String(localized: "Service réduit"), .orange)
		case .significantDelays: (String(localized: "Retards importants"), .orange)
		case .detour: (String(localized: "Déviation"), .orange)
		case .stopMoved: (String(localized: "Arrêt déplacé"), .amber)
		case .modifiedService: (String(localized: "Service modifié"), .amber)
		case .additionalService: (String(localized: "Service renforcé"), .sky)
		case .accessibilityIssue: (String(localized: "Accessibilité"), .sky)
		case .noEffect: (String(localized: "Information"), .neutral)
		case nil: (String(localized: "Perturbation"), .neutral)
		}
	}

	private func label(_ period: ServiceAlert.Period) -> String? {
		let (start, end) = (period.start?.date, period.end?.date)
		return switch (start, end) {
		case (let start?, let end?): String(localized: "Du \(start.formatted(Date.dayPattern)) au \(end.formatted(Date.dayPattern))")
		case (let start?, nil) where start > .now: String(localized: "À partir du \(start.formatted(Date.dayPattern))")
		case (let start?, nil): String(localized: "Depuis le \(start.formatted(Date.dayPattern))")
		case (nil, let end?): String(localized: "Jusqu'au \(end.formatted(Date.dayPattern))")
		case (nil, nil): nil
		}
	}
}

extension String {
	fileprivate var plainText: String {
		replacing(/(?i)<(br|\/p|\/li|\/h\d|\/div)[^>]*>/, with: "\n")
			.replacing(/(?i)<li[^>]*>/, with: "• ")
			.replacing(/<[^>]+>/, with: "")
			.decodingEntities
			.replacing(/\n{3,}/, with: "\n\n")
			.trimmingCharacters(in: .whitespacesAndNewlines)
	}
}

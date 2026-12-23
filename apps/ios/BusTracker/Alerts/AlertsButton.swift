import SwiftUI

struct AlertsButton: View {
	let title: String
	let alerts: [ServiceAlert]
	var isCompact = false
	@State private var isPresented = false

	var body: some View {
		if !alerts.isEmpty {
			Button { isPresented = true } label: {
				if isCompact {
					HStack(spacing: 3) {
						Image(systemName: "exclamationmark.triangle.fill").font(.system(size: 12, weight: .semibold))
						if alerts.count > 1 { Text("\(alerts.count)").font(.achemine(.footnote, bold: true)) }
					}
					.lamp(.amber, isStretched: alerts.count > 1, padding: 8)
					.accessibilityLabel("Info trafic (\(alerts.count))")
				} else {
					Chip(symbol: "exclamationmark.triangle.fill", text: "Info trafic (\(alerts.count))", tone: .amber)
				}
			}
			.buttonStyle(.plain)
			.sheet(isPresented: $isPresented) { AlertsView(title: title, alerts: alerts) }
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
					if let description = alert.description.localized, description != alert.header.localized {
						Text(description.plainText()).font(.achemine(.callout))
					}
					if let href = alert.url.localized, let url = URL(string: href), url.scheme?.hasPrefix("http") == true {
						Link("En savoir plus", destination: url)
					}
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
		case "NO_SERVICE": ("Service interrompu", .red)
		case "REDUCED_SERVICE": ("Service réduit", .orange)
		case "SIGNIFICANT_DELAYS": ("Retards importants", .orange)
		case "DETOUR": ("Déviation", .orange)
		case "STOP_MOVED": ("Arrêt déplacé", .amber)
		case "MODIFIED_SERVICE": ("Service modifié", .amber)
		case "ADDITIONAL_SERVICE": ("Service renforcé", .sky)
		case "ACCESSIBILITY_ISSUE": ("Accessibilité", .sky)
		case "NO_EFFECT": ("Information", .neutral)
		default: ("Perturbation", .neutral)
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

import SwiftUI

/// Caractéristiques de la course, en voyants de tableau de bord : tout tient sur une ligne, sans défiler.
/// Toucher un voyant le déplie, le temps de lire ce qu'il signifie.
struct VehicleLamps: View {
	private struct Lamp: Identifiable {
		let id: String
		let symbol: String
		let label: String
		let tone: Chip.Tone
	}

	let journey: Journey
	let alerts: [ServiceAlert]
	let explainPosition: () -> Void
	@Environment(AppModel.self) private var model
	@State private var expanded: String?

	var body: some View {
		HStack(spacing: 6) {
			if expanded == nil, let network = model.catalog.network(journey.networkId) {
				networkButton(network).transition(.opacity.combined(with: .move(edge: .leading)))
			}
			Spacer(minLength: 0)
			ForEach(lamps) { lamp in
				Button { expanded = expanded == lamp.id ? nil : lamp.id } label: { view(lamp) }
					.buttonStyle(.plain)
					.accessibilityLabel(lamp.label)
			}
			AlertsButton(title: "Perturbations sur la course", alerts: alerts, isCompact: true)
			PositionLamp(journey: journey, absolute: model.settings.absoluteRecordedTime, isCompact: expanded != nil, action: explainPosition)
		}
		.frame(height: 30)
		.animation(.snappy(duration: 0.28), value: expanded)
		.sensoryFeedback(.selection, trigger: expanded)
		.task(id: expanded) {
			guard expanded != nil else { return }
			try? await Task.sleep(for: .seconds(3))
			if !Task.isCancelled { expanded = nil }
		}
	}

	private func networkButton(_ network: Network) -> some View {
		Button { model.showAlone(networkId: network.id) } label: {
			if network.logoHref != nil {
				NetworkLogo(network: network).frame(maxWidth: 84, maxHeight: 26, alignment: .leading)
			} else {
				Text(network.name).font(.footnote.weight(.semibold)).lineLimit(1)
			}
		}
		.buttonStyle(.plain)
		.accessibilityHint("Affiche tout le réseau sur la carte")
	}

	private func view(_ lamp: Lamp) -> some View {
		HStack(spacing: 5) {
			Image(systemName: lamp.symbol).font(.system(size: 13, weight: .semibold))
			if expanded == lamp.id {
				Text(lamp.label).font(.footnote.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.8).transition(.opacity)
			}
		}
		.lamp(lamp.tone, isStretched: expanded == lamp.id)
	}

	private var lamps: [Lamp] {
		var lamps: [Lamp] = []
		switch journey.vehicle?.airConditioning {
		case "PRESENT": lamps.append(.init(id: "air", symbol: "snowflake", label: "Climatisé", tone: .sky))
		case "OUT_OF_SERVICE": lamps.append(.init(id: "air", symbol: "snowflake.slash", label: "Climatisation hors-service", tone: .orange))
		case "ABSENT": lamps.append(.init(id: "air", symbol: "snowflake.slash", label: "Climatisation absente", tone: .neutral))
		default: break
		}
		switch journey.occupancy {
		case "LOW": lamps.append(.init(id: "occupancy", symbol: "person.fill", label: "Faible affluence", tone: .green))
		case "MEDIUM": lamps.append(.init(id: "occupancy", symbol: "person.2.fill", label: "Affluence moyenne", tone: .orange))
		case "HIGH": lamps.append(.init(id: "occupancy", symbol: "person.3.fill", label: "Forte affluence", tone: .red))
		case "NO_PASSENGERS": lamps.append(.init(id: "occupancy", symbol: "nosign", label: "Ne prend pas de voyageur", tone: .red))
		default: break
		}
		if model.settings.showWheelchair {
			let label = journey.wheelchairAccessible.map { $0 ? "Accessible PMR" : "Non accessible PMR" } ?? "Accès PMR inconnu"
			lamps.append(.init(id: "wheelchair", symbol: "figure.roll", label: label, tone: .init(availability: journey.wheelchairAccessible)))
		}
		if model.settings.showBikes {
			let label = journey.bikesAllowed.map { $0 ? "Vélos acceptés" : "Vélos non acceptés" } ?? "Vélos : inconnu"
			lamps.append(.init(id: "bikes", symbol: "bicycle", label: label, tone: .init(availability: journey.bikesAllowed)))
		}
		return lamps
	}
}

/// Nature et âge de la position réunis ; l'antenne s'anime à chaque nouveau relevé.
private struct PositionLamp: View {
	let journey: Journey
	let absolute: Bool
	let isCompact: Bool
	let action: () -> Void

	var body: some View {
		let kind = journey.positionKind
		TimelineView(.periodic(from: .now, by: 1)) { timeline in
			let age = age(at: timeline.date)
			Button(action: action) {
				HStack(spacing: 5) {
					Image(systemName: PositionKind.symbol)
						.font(.system(size: 12, weight: .semibold))
						.symbolEffect(.bounce, value: journey.position.recordedAt)
					if !isCompact {
						Text(kind.label).font(.footnote.weight(.bold))
						Text(age).font(.footnote.weight(.medium).monospacedDigit()).opacity(0.85).contentTransition(.numericText())
					}
				}
				.lineLimit(1)
				.fixedSize()
				.lamp(kind.tone, isStretched: !isCompact)
			}
			.buttonStyle(.plain)
			.accessibilityLabel("Position \(kind.label), relevée \(absolute ? "à" : "il y a") \(age)")
		}
	}

	private func age(at now: Date) -> String {
		let date = journey.position.recordedAt.date
		if absolute { return date.formatted("HH:mm:ss") }
		let seconds = max(0, Int(now.timeIntervalSince(date)))
		return seconds < 60 ? "\(seconds) s" : seconds < 3600 ? "\(seconds / 60) min" : "\(seconds / 3600) h"
	}
}

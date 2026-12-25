import SwiftUI

struct NearbyList: View {
	@Environment(NearbyModel.self) private var model

	var body: some View {
		if model.isLocationDenied {
			ScrollView { Message(symbol: "location.slash", text: "Autorisez la localisation dans les réglages de la montre pour voir les prochains passages.") }
		} else {
			switch model.passages {
			case .loaded(let passages): PassageList(passages: passages, isPositionApproximate: model.isPositionApproximate)
			case .unavailable: ScrollView { Message(symbol: "wifi.slash", text: "Les départs à proximité sont indisponibles.") }
			case .loading where model.isPositionUnavailable:
				ScrollView { Message(symbol: "location.slash", text: "Votre position est introuvable pour le moment.") }
			case .loading: ProgressView("Recherche des départs…").font(.achemine(.footnote))
			}
		}
	}
}

/// `List` impose sa façon de retirer une ligne ; une pile laisse les départs passés sortir par la droite.
private struct PassageList: View {
	let passages: [Passage]
	let isPositionApproximate: Bool
	@Environment(\.accessibilityReduceMotion) private var reduceMotion

	var body: some View {
		TimelineView(.periodic(from: .now, by: 5)) { timeline in
			// Écran en veille, la liste n'est plus rafraîchie : les passages révolus s'en retirent d'eux-mêmes.
			let upcoming = passages.filter { $0.departure.time.date > timeline.date.addingTimeInterval(-60) }
			ScrollView {
				VStack(spacing: 6) {
					ForEach(upcoming) { passage in
						Group {
							if passage.departure.callsEndpoint != nil {
								NavigationLink(value: passage) { PassageCard(passage: passage, now: timeline.date) }.buttonStyle(.plain)
							} else {
								PassageCard(passage: passage, now: timeline.date)
							}
						}
						.transition(.asymmetric(insertion: .opacity, removal: removal))
					}
					if passages.isEmpty {
						Message(symbol: "moon.zzz", text: "Aucun départ atteignable à pied dans les deux prochaines heures.")
					} else if upcoming.isEmpty {
						ProgressView()
					} else if isPositionApproximate {
						Text("Position approximative : activez la position exacte dans les réglages.")
							.font(.achemine(.caption2))
							.foregroundStyle(.secondary)
					}
				}
				.padding(.horizontal, 8)
				.animation(.smooth(duration: 0.6), value: upcoming.map(\.id))
			}
		}
	}

	private var removal: AnyTransition { reduceMotion ? .opacity : .move(edge: .trailing).combined(with: .opacity) }
}

private struct PassageCard: View {
	let passage: Passage
	let now: Date

	var body: some View {
		let departure = passage.departure
		VStack(alignment: .leading, spacing: 3) {
			HStack(spacing: 6) {
				LinePill(line: passage.line, height: 24, maxWidth: 76).accessibilityLabel(passage.line.label)
				if let onDemand = departure.onDemand {
					Image(systemName: onDemand.symbol).font(.caption2).foregroundStyle(.secondary).accessibilityLabel(onDemand.label)
				}
				Spacer(minLength: 0)
				HStack(alignment: .top, spacing: 2) {
					if departure.isRealtime { RealtimeMark() }
					Text(departure.time.label(absolute: false, now: now, imminent: "< 1 min")).font(.achemine(.headline, bold: true))
				}
				.fixedSize()
				.foregroundStyle(departure.accent)
			}
			if let code = departure.missionCode { Text(code).font(.caption2.monospaced().bold()).foregroundStyle(.secondary) }
			HStack(spacing: 4) {
				Text(departure.destination ?? departure.stopName).font(.achemine(.subheadline, bold: true)).lineLimit(2)
				if departure.callsEndpoint != nil {
					Spacer(minLength: 0)
					Image(systemName: "chevron.right").font(.caption2.bold()).foregroundStyle(.tertiary).accessibilityHidden(true)
				}
			}
			ViewThatFits(in: .horizontal) {
				HStack(spacing: 4) {
					stop.fixedSize()
					if departure.distance != nil { Text("•").accessibilityHidden(true) }
					distance.fixedSize()
				}
				VStack(alignment: .leading, spacing: 2) {
					stop
					distance
				}
			}
			.font(.achemine(.caption))
			.foregroundStyle(.secondary)
			if let note = departure.note() {
				Text(note).font(.achemine(.caption2, bold: true)).foregroundStyle(departure.accent)
			}
		}
		.frame(maxWidth: .infinity, alignment: .leading)
		.padding(10)
		.background(Color(hex: "222223"), in: .rect(cornerRadius: 16))
		.accessibilityElement(children: .combine)
	}

	private var stop: some View {
		HStack(spacing: 4) {
			Text(passage.departure.stopAreaName ?? passage.departure.stopName).lineLimit(2)
			if let platform = passage.departure.platformName { PlatformBadge(code: platform).fixedSize() }
		}
	}

	@ViewBuilder private var distance: some View {
		if let label = passage.departure.distanceLabel { Text(label) }
	}
}

struct Message: View {
	let symbol: String
	let text: String

	var body: some View {
		VStack(spacing: 8) {
			Image(systemName: symbol).font(.title2).foregroundStyle(.secondary).accessibilityHidden(true)
			Text(text).font(.achemine(.footnote)).multilineTextAlignment(.center)
		}
		.frame(maxWidth: .infinity)
		.padding(.horizontal, 4)
	}
}

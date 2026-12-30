import SwiftUI

struct JourneyFaresView: View {
	let fares: JourneyFares
	let calls: [Call]
	let line: Line?
	@State private var topInset: CGFloat = 0

	var body: some View {
		HalfSheet(title: "Tarifs") {
			List {
				Section("Prix") { ForEach(Array(fares.fares.enumerated()), id: \.offset) { FareRow(fare: $1, fares: fares) } }
				let methods = fares.paymentMethods
				if !methods.isEmpty {
					Section("Moyens de paiement") {
						ForEach(methods, id: \.self) { PaymentRow(method: $0) }
						if UIDevice.current.userInterfaceIdiom == .phone, methods.contains(where: { $0.type == .bankCard }) { WalletButton() }
					}
				}
				if !groups.isEmpty {
					Section("Zones tarifaires") {
						VStack(spacing: 0) {
							ForEach(groups, id: \.id) { group in
								VStack(spacing: 0) {
									ForEach(group.calls, id: \.stopOrder) { call in
										FareCallRow(call: call, isFirst: call.stopOrder == calls.first?.stopOrder, isLast: call.stopOrder == calls.last?.stopOrder, color: color)
									}
								}
								.padding(.trailing, ZoneBand.width + 12)
								.overlay(alignment: .trailing) { ZoneBand(name: fares.zoneName(group.zoneIds), topInset: topInset) }
							}
						}
						.padding(.vertical, 6)
					}
				}
			}
			.onScrollGeometryChange(for: CGFloat.self, of: \.contentInsets.top) { topInset = $1 }
		}
	}

	private var color: Color { line.map { Color($0.colors.background) } ?? .secondary }

	private struct Group {
		let zoneIds: [String]
		var calls: [Call]

		var id: Int { calls[0].stopOrder }
	}

	private var groups: [Group] {
		guard !fares.zones.isEmpty else { return [] }
		return calls.reduce(into: []) { groups, call in
			let zoneIds = fares.zoneIds(at: call.stopOrder)
			if groups.last?.zoneIds == zoneIds {
				groups[groups.count - 1].calls.append(call)
			} else {
				groups.append(.init(zoneIds: zoneIds, calls: [call]))
			}
		}
	}
}

private struct FareRow: View {
	let fare: JourneyFares.Fare
	let fares: JourneyFares

	var body: some View {
		HStack(spacing: 8) {
			VStack(alignment: .leading, spacing: 1) {
				if fares.zones.isEmpty {
					Text("Toute la course").font(.achemine(.callout))
				} else if fare.from == fare.to {
					Text(fares.zoneTitle(fare.from)).font(.achemine(.callout))
				} else {
					Text("\(fares.zoneName(fare.from)) \(Image(systemName: fare.bothWays ? "arrow.left.and.right" : "arrow.right")) \(fares.zoneName(fare.to))").font(.achemine(.callout))
				}
				Text(fare.name).font(.achemine(.caption)).foregroundStyle(.secondary)
			}
			Spacer(minLength: 4)
			Text(fare.label()).font(.achemine(.headline, bold: true)).monospacedDigit()
		}
		.accessibilityElement(children: .combine)
	}
}

private struct PaymentRow: View {
	let method: JourneyFares.PaymentMethod

	var body: some View {
		HStack(spacing: 12) {
			Image(systemName: method.type.symbol).foregroundStyle(.secondary).frame(width: 24)
			VStack(alignment: .leading, spacing: 1) {
				Text(method.name ?? method.type.label).font(.achemine(.callout))
				if let restriction = method.restriction {
					Text("Uniquement à \(restriction)").font(.achemine(.caption)).foregroundStyle(.secondary)
				}
			}
			Spacer(minLength: 4)
			if let price = method.ownPrice { Text(price).font(.achemine(.callout, bold: true)) }
		}
		.accessibilityElement(children: .combine)
	}
}

private struct WalletButton: View {
	@Environment(\.openURL) private var openURL

	var body: some View {
		ActionButton(title: "Ouvrir Cartes", symbol: "wallet.bifold") {
			if let url = URL(string: "shoebox://") { openURL(url) }
		}
	}
}

private struct FareCallRow: View {
	let call: Call
	let isFirst: Bool
	let isLast: Bool
	let color: Color

	var body: some View {
		let state = CallState(call: call, lineType: nil, isAdded: false, isCurrent: false, isLast: isLast, now: .now)
		HStack(spacing: 12) {
			CallTrack(state: state, isFirst: isFirst, hasPrevious: false, color: color)
			Text(call.stopName)
				.font(.achemine(.callout))
				.strikethrough(state.kind == .skipped)
				.foregroundStyle(state.kind == .skipped ? .secondary : .primary)
				.lineLimit(2)
				.padding(.vertical, 6)
				.frame(maxWidth: .infinity, alignment: .leading)
		}
		.frame(minHeight: 38)
		.accessibilityElement(children: .combine)
	}
}

private struct ZoneBand: View {
	let name: String
	let topInset: CGFloat

	static let width: CGFloat = 92

	var body: some View {
		GeometryReader { geometry in
			let height = geometry.size.height
			let visible = geometry.bounds(of: .scrollView) ?? .init(origin: .zero, size: geometry.size)
			let center = (max(0, visible.minY + topInset) + min(height, visible.maxY)) / 2
			let margin = min(28, height / 2)
			Text(name)
				.font(.achemine(.footnote))
				.foregroundStyle(.secondary)
				.lineLimit(3)
				.minimumScaleFactor(0.8)
				.frame(width: geometry.size.width - 12, alignment: .leading)
				.position(x: geometry.size.width / 2 + 6, y: min(max(center, margin), height - margin))
		}
		.frame(width: Self.width)
		.overlay(alignment: .leading) { Capsule().fill(.tertiary).frame(width: 2).padding(.vertical, 5) }
	}
}

extension JourneyFares {
	fileprivate func zoneName(_ id: String?) -> String { zone(id)?.name ?? String(localized: "Autres arrêts") }

	fileprivate func zoneTitle(_ id: String?) -> String {
		guard let name = zone(id)?.name, !name.localizedCaseInsensitiveContains("zone") else { return zoneName(id) }
		return String(localized: "Zone \(name)")
	}

	fileprivate func zoneName(_ ids: [String]) -> String { ids.isEmpty ? zoneName(nil) : ids.map { zoneName($0) }.formatted(.list(type: .or)) }
}

extension JourneyFares {
	fileprivate struct PaymentMethod: Hashable {
		let type: MediaType
		let name: String?
		let ownPrice: String?
		let restriction: String?
	}

	fileprivate var paymentMethods: [PaymentMethod] {
		let paid = fares.filter { $0.amount > 0 }
		var seen: [Media] = []
		for media in paid.flatMap(\.media) where !seen.contains(where: { $0.type == media.type && $0.name == media.name }) { seen.append(media) }
		return seen.map { media in
			let isSame = { (other: Media) in other.type == media.type && other.name == media.name }
			let accepting = paid.filter { $0.media.contains(where: isSame) }
			let own = accepting.flatMap { fare in fare.media.filter { isSame($0) && $0.amount != fare.amount }.map { fare.label($0.amount) } }
			return .init(
				type: media.type, name: media.name, ownPrice: own.isEmpty ? nil : own.uniqued.formatted(.list(type: .or)),
				restriction: accepting.count == paid.count ? nil : accepting.map { $0.label() }.uniqued.formatted(.list(type: .and)))
		}
	}
}

extension [String] {
	fileprivate var uniqued: [String] { reduce(into: []) { if !$0.contains($1) { $0.append($1) } } }
}

extension JourneyFares.MediaType {
	fileprivate var symbol: String {
		switch self {
		case .none, .paper, .unknown: "ticket"
		case .transitCard: "person.text.rectangle"
		case .bankCard: "creditcard"
		case .app: "iphone"
		}
	}

	fileprivate var label: String {
		switch self {
		case .none, .unknown: String(localized: "Espèces")
		case .paper: String(localized: "Ticket papier")
		case .transitCard: String(localized: "Carte de transport")
		case .bankCard: String(localized: "Carte bancaire sans contact")
		case .app: String(localized: "Application mobile")
		}
	}
}

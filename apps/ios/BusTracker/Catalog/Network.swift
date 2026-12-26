import SwiftUI

nonisolated struct Region: Decodable, Identifiable, Equatable, Sendable {
	let id: Int
	let name: String
	let sortOrder: Int
}

nonisolated struct Network: Decodable, Identifiable, Equatable, Sendable {
	enum ActivityLevel: String, OpenEnum, Sendable {
		case line = "LINE", journey = "JOURNEY", journeyCalls = "JOURNEY_CALLS"
		static let unknown = line
	}

	let id: Int
	let name: String
	let authority: String?
	private let countryCode: String?
	private let timezone: String?
	let logoHref: String?
	let darkModeLogoHref: String?
	let color: String?
	let hasVehiclesFeature: Bool
	let activityLevel: ActivityLevel?
	let regionId: Int?
	private let embedMapCenter: [Double]?
	let operators: [Operator]?
	/// Absentes tant que le réseau n'est connu que par la liste des réseaux.
	var lines: [Line]?

	var country: String { countryCode ?? "FR" }
	var timeZone: TimeZone { timezone.flatMap(TimeZone.init(identifier:)) ?? .current }
	var defaultViewport: Viewport? { embedMapCenter.flatMap(Viewport.init(longitudeLatitudeZoom:)) }

	func logoHref(in colorScheme: ColorScheme) -> String? { colorScheme == .dark ? darkModeLogoHref ?? logoHref : logoHref }

	func matches(_ query: String) -> Bool { "\(name) \(authority ?? "")".matches(query) }

	/// Un mot plus court (« de », « en ») ne suffit pas à désigner un réseau.
	private static let minimumNameWordLength = 3

	/// Ce que la recherche demande à ce réseau : « 15 » pour « LiA 15 ». Rien si elle ne le nomme pas, ou ne dit rien d'autre.
	func request(in query: String) -> String? {
		let words = query.searchWords, nameWords = Set(name.searchWords)
		guard words.contains(where: { $0.count >= Self.minimumNameWordLength && nameWords.contains($0) }) else { return nil }
		let others = words.filter { !nameWords.contains($0) }
		return others.isEmpty ? nil : others.joined(separator: " ")
	}
}

nonisolated struct Operator: Decodable, Identifiable, Equatable, Sendable {
	let id: Int
	let name: String
}

nonisolated extension Endpoint {
	static var networks: Endpoint<[Network]> { .init("networks") }
	static var regions: Endpoint<[Region]> { .init("regions") }

	/// Lignes et exploitants compris.
	static func network(_ id: Int) -> Endpoint<Network> {
		.init("networks", "\(id)", query: [.init("withDetails", true)])
	}
}

struct NetworkLogo: View {
	let network: Network?
	@Environment(\.colorScheme) private var colorScheme

	var body: some View {
		let isDark = colorScheme == .dark
		if let network, let logo = network.logoHref(in: colorScheme) {
			let needsBackdrop = isDark && network.darkModeLogoHref == nil
			RemotePicture(href: logo) { Color.clear }
				.padding(needsBackdrop ? 3 : 0)
				.background(needsBackdrop ? Color.white : .clear, in: .rect(cornerRadius: 5))
				.accessibilityLabel(network.name)
		} else {
			let color = UIColor(hex: network?.color).map(Color.init(uiColor:)) ?? .secondary
			Image(systemName: "bus.fill")
				.font(.callout)
				.foregroundStyle(color)
				.frame(maxWidth: .infinity, maxHeight: .infinity)
				.background(color.opacity(0.15), in: .rect(cornerRadius: 8))
				.accessibilityHidden(true)
		}
	}
}

struct NetworkLabel: View {
	let network: Network
	let isFavorite: Bool

	var body: some View {
		HStack(spacing: 12) {
			NetworkLogo(network: network).frame(width: 58, height: 36)
			VStack(alignment: .leading, spacing: 1) {
				Text(network.name).font(.achemine(.body, bold: true)).lineLimit(1)
				if let authority = network.authority { Text(authority).font(.achemine(.caption)).foregroundStyle(.secondary).lineLimit(1) }
			}
			Spacer(minLength: 0)
			if isFavorite { FavoriteMark() }
		}
	}
}

struct RegionLabel: View {
	let region: Region
	let networks: [Network]

	var body: some View {
		HStack(spacing: 6) {
			VStack(alignment: .leading, spacing: 1) {
				Text(region.name).font(.achemine(.body, bold: true))
				Text(counted(networks.count, "réseau", "réseaux")).font(.achemine(.caption)).foregroundStyle(.secondary)
			}
			Spacer(minLength: 4)
			ForEach(networks.filter { $0.logoHref != nil }.uniqued(by: \.logoHref).prefix(3)) {
				NetworkLogo(network: $0).frame(width: 38, height: 26)
			}
		}
	}
}

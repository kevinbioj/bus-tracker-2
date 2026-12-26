import SwiftUI

extension Network {
	func logoHref(in colorScheme: ColorScheme) -> String? { colorScheme == .dark ? darkModeLogoHref ?? logoHref : logoHref }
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

	var body: some View {
		HStack(spacing: 12) {
			NetworkLogo(network: network).frame(width: 58, height: 36)
			VStack(alignment: .leading, spacing: 1) {
				Text(network.name).font(.achemine(.body, bold: true)).lineLimit(1)
				if let authority = network.authority { Text(authority).font(.achemine(.caption)).foregroundStyle(.secondary).lineLimit(1) }
			}
			Spacer(minLength: 0)
			FavoriteMark(favorite: .network(network.id))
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

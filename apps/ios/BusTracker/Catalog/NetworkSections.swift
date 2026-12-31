import SwiftUI

struct NetworkSections<Link: Hashable, Row: View>: View {
	let networks: [Network]
	var regionsFooter: LocalizedStringKey?
	let link: (_ regionId: Int) -> Link
	@ViewBuilder let row: (Network) -> Row
	@Environment(AppModel.self) private var model

	var body: some View {
		let favorites = model.favorites(among: networks)
		let (regions, others) = model.catalog.byRegion(networks)
		if !favorites.isEmpty { Section(title: "Réseaux favoris") { ForEach(favorites, content: row) } }
		if !regions.isEmpty || (regionsFooter != nil && !networks.isEmpty) {
			let links = ForEach(regions, id: \.region.id) { region, networks in
				NavigationLink(value: link(region.id)) { RegionLabel(region: region, networks: networks) }
			}
			if let regionsFooter {
				Section(title: "Régions", footer: regionsFooter) { links }
			} else {
				Section(title: "Régions") { links }
			}
		}
		if !others.isEmpty { Section(title: "Autres réseaux") { ForEach(others, content: row) } }
	}
}

struct RegionNetworks<Row: View>: View {
	let id: Int
	let networks: [Network]
	@ViewBuilder let row: (Network) -> Row
	@Environment(AppModel.self) private var model

	var body: some View {
		List(networks.filter { $0.regionId == id }, rowContent: row).navigationTitle(model.catalog.region(id)?.name ?? "")
	}
}

import SwiftUI

struct JourneyBar<Heading: View>: View {
	let network: Network?
	let hasGirouette: Bool
	@ViewBuilder let heading: Heading
	@Environment(AppModel.self) private var model
	@Environment(\.colorScheme) private var colorScheme

	private var barButtonWidth: CGFloat { 56 }

	var body: some View {
		let isRoot = model.sheet.path.isEmpty
		BarLayout(offset: isRoot ? max(barButtonWidth, model.sheetTrailingInset) / 2 : 0) {
			ZStack {
				if let network { networkButton(network).environment(\.colorScheme, hasGirouette ? .dark : colorScheme) }
			}
			ZStack { heading }
		}
	}

	private func networkButton(_ network: Network) -> some View {
		Button { model.showAlone(networkId: network.id) } label: {
			if network.logoHref != nil {
				NetworkLogo(network: network).frame(width: 76, height: 32, alignment: .leading)
			} else {
				Text(network.name).font(.achemine(.caption, bold: true)).lineLimit(2).frame(maxWidth: 76, alignment: .leading)
			}
		}
		.buttonStyle(.plain)
		.accessibilityHint("Affiche tout le réseau sur la carte")
	}
}

/// `offset` : écart entre le milieu de la barre et celui de la place offerte, que décale le bouton de fermeture.
private struct BarLayout: Layout {
	let offset: CGFloat
	private let spacing: CGFloat = 10

	func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache _: inout ()) -> CGSize {
		.init(width: proposal.replacingUnspecifiedDimensions(by: .init(width: 1000, height: 44)).width, height: 44)
	}

	func placeSubviews(in bounds: CGRect, proposal _: ProposedViewSize, subviews: Subviews, cache _: inout ()) {
		let logo = subviews[0].sizeThatFits(.unspecified)
		subviews[0].place(at: .init(x: bounds.minX, y: bounds.midY), anchor: .leading, proposal: .unspecified)
		let start = bounds.minX + (logo.width > 0 ? logo.width + spacing : 0)
		let available = ProposedViewSize(width: max(0, bounds.maxX - start), height: bounds.height)
		let width = min(subviews[1].sizeThatFits(available).width, bounds.maxX - start)
		let x = min(max(start, bounds.midX + offset - width / 2), bounds.maxX - width)
		subviews[1].place(at: .init(x: x, y: bounds.midY), anchor: .leading, proposal: .init(width: width, height: bounds.height))
	}
}

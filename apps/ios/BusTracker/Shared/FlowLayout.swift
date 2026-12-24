import SwiftUI

/// De gauche à droite, en passant au rang suivant quand la largeur manque.
struct FlowLayout: Layout {
	let spacing: CGFloat

	func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache _: inout ()) -> CGSize {
		let frames = frames(of: subviews, within: proposal.width ?? .infinity)
		return .init(width: frames.map(\.maxX).max() ?? 0, height: frames.map(\.maxY).max() ?? 0)
	}

	func placeSubviews(in bounds: CGRect, proposal _: ProposedViewSize, subviews: Subviews, cache _: inout ()) {
		for (subview, frame) in zip(subviews, frames(of: subviews, within: bounds.width)) {
			subview.place(at: .init(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY), proposal: .init(frame.size))
		}
	}

	private func frames(of subviews: Subviews, within width: CGFloat) -> [CGRect] {
		var origin = CGPoint.zero
		var rowHeight: CGFloat = 0
		return subviews.map { subview in
			let size = subview.sizeThatFits(.unspecified)
			// La marge absorbe l'arrondi entre la largeur mesurée et celle accordée.
			if origin.x > 0, origin.x + size.width > width + 0.5 {
				origin = .init(x: 0, y: origin.y + rowHeight + spacing)
				rowHeight = 0
			}
			defer {
				origin.x += size.width + spacing
				rowHeight = max(rowHeight, size.height)
			}
			return .init(origin: origin, size: size)
		}
	}
}

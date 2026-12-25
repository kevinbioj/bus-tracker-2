import SwiftUI

/// Tronçon de la ligne à hauteur d'un arrêt, qui s'efface vers le haut au premier affiché.
struct CallTrack: View {
	#if os(watchOS)
	private static let background = Color.black
	#else
	private static let background = Color(.systemBackground)
	#endif

	let state: CallState
	/// Premier arrêt affiché.
	let isFirst: Bool
	/// Un arrêt précède celui-ci, affiché ou déjà desservi.
	let hasPrevious: Bool
	let isLarge: Bool
	let color: Color

	var body: some View {
		ZStack {
			VStack(spacing: 0) {
				ZStack(alignment: .bottom) {
					Rectangle().fill(color).opacity(isFirst ? 0 : 1)
					Rectangle()
						.fill(LinearGradient(colors: [color.opacity(0), color], startPoint: .top, endPoint: .bottom))
						.padding(.top, -12)
						.scaleEffect(y: hasPrevious ? 1 : 0, anchor: .bottom)
						.opacity(isFirst ? 1 : 0)
				}
				.animation(.easeOut(duration: 0.8), value: hasPrevious)
				Rectangle().fill(state.isLast ? .clear : color)
			}
			.frame(width: 4)
			if state.kind == .skipped {
				Image(systemName: "xmark.circle.fill").foregroundStyle(.white, Color.cancelled).font(.system(size: 14))
			} else {
				Circle()
					.fill(state.kind == .extra ? Color.extraCall : Self.background)
					.stroke(color, lineWidth: 3)
					.frame(width: isLarge ? 14 : 11, height: isLarge ? 14 : 11)
			}
		}
		.frame(width: 16)
	}
}

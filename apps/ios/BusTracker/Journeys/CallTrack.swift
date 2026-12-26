import SwiftUI

struct CallTrack: View {
	let state: CallState
	let isFirst: Bool
	/// Un arrêt précède celui-ci, affiché ou déjà desservi.
	let hasPrevious: Bool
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
				let size: CGFloat = state.isEmphasized ? 14 : 11
				Circle()
					.fill(state.kind == .extra ? Color.extraCall : Color.systemBackground)
					.stroke(color, lineWidth: 3)
					.frame(width: size, height: size)
			}
		}
		.frame(width: 16)
	}
}

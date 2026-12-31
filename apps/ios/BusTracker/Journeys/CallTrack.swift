import SwiftUI

struct CallFade {
	fileprivate var above = 1.0
	fileprivate(set) var row = 1.0
	fileprivate var below = 1.0

	init() {}

	init(index: Int, next: Int) {
		let (past, between) = (0.5, 0.75)
		row = index < next ? past : 1
		above = index < next ? past : index == next && index > 0 ? between : 1
		below = index == next - 1 ? between : row
	}
}

struct CallTrack: View {
	let kind: CallKind
	let isEmphasized: Bool
	let isFirst: Bool
	let isLast: Bool
	let hasPrevious: Bool
	let color: Color
	var fade = CallFade()

	var body: some View {
		ZStack {
			VStack(spacing: 0) {
				ZStack(alignment: .bottom) {
					Rectangle().fill(color).padding(.top, -1).opacity(isFirst ? 0 : 1)
					Rectangle()
						.fill(LinearGradient(colors: [color.opacity(0), color], startPoint: .top, endPoint: .bottom))
						.padding(.top, -12)
						.scaleEffect(y: hasPrevious ? 1 : 0, anchor: .bottom)
						.opacity(isFirst ? 1 : 0)
				}
				.animation(.easeOut(duration: 0.8), value: hasPrevious)
				Rectangle().fill(isLast ? .clear : color).padding(.bottom, -1)
			}
			.frame(width: 4)
			if kind == .skipped {
				Image(systemName: "xmark.circle.fill").foregroundStyle(.white, Color.cancelled).font(.system(size: 14))
			} else {
				let size: CGFloat = isEmphasized ? 14 : 11
				Circle()
					.fill(kind == .extra ? Color.extraCall : Color.systemBackground)
					.stroke(color, lineWidth: 3)
					.frame(width: size, height: size)
			}
		}
		.frame(width: 16)
		.compositingGroup()
		.mask { mask }
	}

	private var mask: some View {
		VStack(spacing: 0) {
			Color.black.opacity(isFirst ? fade.above : 0).frame(height: 12)
			LinearGradient(
				colors: [fade.above, fade.row, fade.below].map { .black.opacity($0) }, startPoint: .top, endPoint: .bottom)
			// Les tronçons se chevauchent, sans quoi un arrondi de pixel laisse un joint ; estompés, c'est le chevauchement qui se verrait.
			Color.black.opacity(fade.below == 1 ? 1 : 0).frame(height: 1)
		}
		.padding(.top, -12)
		.padding(.bottom, -1)
		.padding(.horizontal, -2)
	}
}

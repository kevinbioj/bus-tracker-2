import UIKit

protocol MarkerDrawing: Hashable {
	func draw() -> UIImage
}

extension MarkerDrawing {
	var image: UIImage { MarkerImage.cached(self) }
}

enum MarkerImage {
	static let scale: CGFloat = 3

	private static var cache: [AnyHashable: UIImage] = [:]

	fileprivate static func cached(_ drawing: some MarkerDrawing) -> UIImage {
		if let image = cache[drawing] { return image }
		if cache.count > 3000 { cache.removeAll() }
		let image = drawing.draw()
		cache[drawing] = image
		return image
	}

	static func render(_ size: CGSize, _ draw: @escaping (CGContext) -> Void) -> UIImage {
		let format = UIGraphicsImageRendererFormat.preferred()
		format.scale = scale
		return UIGraphicsImageRenderer(size: size, format: format).image { draw($0.cgContext) }
	}
}

struct TagDrawing: MarkerDrawing {
	let text: String
	let colors: LineColors
	var opacity = 1.0
	/// Grisée, mais sans rien laisser voir de ce qui passe derrière.
	var isMuted = false
	var fontSize = 11.0
	var margin = 4.0
	var minimumWidth = 0.0

	func draw() -> UIImage {
		let attributes: [NSAttributedString.Key: Any] = [
			.font: UIFont.achemine(size: fontSize, bold: true),
			.foregroundColor: colors.foreground,
		]
		let textSize = (text as NSString).size(withAttributes: attributes)
		let size = CGSize(width: max(minimumWidth, ceil(textSize.width) + 2 * margin), height: ceil(textSize.height) + 2)
		return MarkerImage.render(size) { _ in
			let shape = UIBezierPath(roundedRect: .init(origin: .zero, size: size), cornerRadius: 4)
			if isMuted {
				UIColor(hex: Palette.gray)!.setFill()
				shape.fill()
			}
			colors.background.withAlphaComponent(isMuted ? 0.4 : opacity).setFill()
			shape.fill()
			(text as NSString).draw(at: .init(x: (size.width - textSize.width) / 2, y: 1), withAttributes: attributes)
		}
	}
}

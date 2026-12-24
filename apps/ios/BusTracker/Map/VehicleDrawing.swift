import UIKit

/// D'après `vehicles-markers-layer.tsx`.
enum VehicleDrawing: MarkerDrawing {
	case disc(LineColors, isSelected: Bool)
	/// Pointe tournée vers le nord, à faire pivoter autour du centre de l'image.
	case bearing(LineColors, isSelected: Bool)
	case glow(LineColors)

	func draw() -> UIImage {
		switch self {
		case .disc(let colors, let isSelected): Self.disc(colors, isSelected: isSelected)
		case .bearing(let colors, let isSelected): Self.bearing(colors, isSelected: isSelected)
		case .glow(let colors): Self.glow(colors)
		}
	}

	static let size = CGSize(width: 44, height: 44)
	private static let dotSize = CGSize(width: 24, height: 24)
	private static let selectedScale = 1.3
	private static let glowRadius = 12.0

	private static func marker(_ size: CGSize, isSelected: Bool, _ draw: @escaping (CGContext) -> Void) -> UIImage {
		guard isSelected else { return MarkerImage.render(size, draw) }
		let margin = 2 * glowRadius
		let selectedSize = CGSize(width: size.width * selectedScale + 2 * margin, height: size.height * selectedScale + 2 * margin)
		return MarkerImage.render(selectedSize) { context in
			context.translateBy(x: margin, y: margin)
			context.scaleBy(x: selectedScale, y: selectedScale)
			draw(context)
		}
	}

	private static func glow(_ color: UIColor, in context: CGContext, _ silhouette: (CGContext) -> Void) {
		context.saveGState()
		context.setShadow(offset: .zero, blur: glowRadius, color: color.cgColor)
		context.setFillColor(color.cgColor)
		context.setStrokeColor(color.cgColor)
		// Une seule ombre serait trop pâle pour se voir sur la carte.
		for _ in 1...2 { silhouette(context) }
		context.restoreGState()
	}

	private static let discArea = CGRect(origin: .zero, size: dotSize).insetBy(dx: 3.25, dy: 3.25)

	private static func disc(_ colors: LineColors, isSelected: Bool) -> UIImage {
		marker(dotSize, isSelected: isSelected) { context in
			context.setShadow(offset: .init(width: 0, height: 0.5), blur: 1.5, color: UIColor.black.withAlphaComponent(0.35).cgColor)
			context.setFillColor(colors.foreground.cgColor)
			context.fillEllipse(in: discArea)
			context.setShadow(offset: .zero, blur: 0, color: nil)
			context.setFillColor(colors.background.cgColor)
			context.fillEllipse(in: discArea.insetBy(dx: 2.5, dy: 2.5))
		}
	}

	private static func glow(_ colors: LineColors) -> UIImage {
		marker(dotSize, isSelected: true) { glow(colors.background, in: $0) { $0.fillEllipse(in: discArea) } }
	}

	/// La base de la pointe, contour compris, tient dans le disque du véhicule : ses coins n'en dépassent pas.
	private static func bearing(_ colors: LineColors, isSelected: Bool) -> UIImage {
		let path = CGMutablePath()
		path.addLines(between: [.init(x: 22, y: 4.5), .init(x: 28.5, y: 19.5), .init(x: 15.5, y: 19.5)])
		path.closeSubpath()
		func outline(_ context: CGContext) {
			context.addPath(path)
			context.strokePath()
		}
		return marker(size, isSelected: isSelected) { context in
			context.setLineJoin(.round)
			context.setLineWidth(3)
			if isSelected { glow(colors.background, in: context, outline) }
			context.setStrokeColor(colors.foreground.cgColor)
			outline(context)
			context.setFillColor(colors.background.cgColor)
			context.addPath(path)
			context.fillPath()
		}
	}
}

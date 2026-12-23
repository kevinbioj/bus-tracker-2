import UIKit

/// Dessins des marqueurs, repris de `vehicles-markers-layer.tsx` et `stop-icon.ts`. Chacun est gardé en
/// cache : à l'écran, un marqueur n'est qu'une image déjà prête.
enum MarkerImage: Hashable {
	static let scale: CGFloat = 3

	case vehicle(LineColors)
	/// Pointe tournée vers le nord, à faire pivoter autour du centre de l'image.
	case bearing(LineColors)
	case halo(LineColors)
	case tag(String, LineColors, opacity: Double, fontSize: Double = 11)
	/// Arrêt de la course sélectionnée : supprimé, il devient une croix ; supplémentaire, il passe au jaune.
	case call(LineColors, Journey.CallKind)
	case stop(VehicleType, isSelected: Bool)
	/// Nom de l'arrêt et lignes qui le desservent. Ses marges d'alignement écartent les indices de ligne.
	case stopName(String, badges: [StopMark.Badge], isDark: Bool)

	private static var cache: [MarkerImage: UIImage] = [:]

	var image: UIImage {
		if let image = Self.cache[self] { return image }
		if Self.cache.count > 3000 { Self.cache.removeAll() }
		let image = draw()
		Self.cache[self] = image
		return image
	}

	private func draw() -> UIImage {
		switch self {
		case .vehicle(let colors): Self.vehicle(colors)
		case .bearing(let colors): Self.bearing(colors)
		case .halo(let colors): Self.halo(colors.background)
		case .tag(let text, let colors, let opacity, let fontSize): Self.tag(text, colors, opacity: opacity, fontSize: fontSize)
		case .call(let colors, let kind): Self.call(colors, kind)
		case .stop(let mode, let isSelected): Self.stop(mode, color: isSelected ? .branding : .stopSign)
		case .stopName(let name, let badges, let isDark): Self.stopName(name, badges: badges, isDark: isDark)
		}
	}

	private static func render(_ size: CGSize, _ draw: @escaping (CGContext) -> Void) -> UIImage {
		let format = UIGraphicsImageRendererFormat.preferred()
		format.scale = scale
		return UIGraphicsImageRenderer(size: size, format: format).image { draw($0.cgContext) }
	}

	// MARK: Véhicules

	private static func vehicle(_ colors: LineColors) -> UIImage {
		let size = VehicleAnnotationView.dotSize
		return render(size) { context in
			let rect = CGRect(origin: .zero, size: size).insetBy(dx: 3.25, dy: 3.25)
			context.setShadow(offset: .init(width: 0, height: 0.5), blur: 1.5, color: UIColor.black.withAlphaComponent(0.35).cgColor)
			context.setFillColor(colors.foreground.cgColor)
			context.fillEllipse(in: rect)
			context.setShadow(offset: .zero, blur: 0, color: nil)
			context.setFillColor(colors.background.cgColor)
			context.fillEllipse(in: rect.insetBy(dx: 2.5, dy: 2.5))
		}
	}

	private static func bearing(_ colors: LineColors) -> UIImage {
		render(VehicleAnnotationView.size) { context in
			let path = CGMutablePath()
			path.addLines(between: [.init(x: 22, y: 4), .init(x: 29.5, y: 18), .init(x: 14.5, y: 18)])
			path.closeSubpath()
			context.setLineJoin(.round)
			context.setLineWidth(3)
			context.setStrokeColor(colors.foreground.cgColor)
			context.addPath(path)
			context.strokePath()
			context.setFillColor(colors.background.cgColor)
			context.addPath(path)
			context.fillPath()
		}
	}

	private static func halo(_ color: UIColor) -> UIImage {
		let size = VehicleAnnotationView.haloSize
		return render(size) { context in
			let rect = CGRect(origin: .zero, size: size)
			context.setFillColor(color.withAlphaComponent(0.22).cgColor)
			context.fillEllipse(in: rect.insetBy(dx: 1, dy: 1))
			context.setStrokeColor(color.withAlphaComponent(0.6).cgColor)
			context.setLineWidth(1.5)
			context.strokeEllipse(in: rect.insetBy(dx: 1.5, dy: 1.5))
		}
	}

	private static func tag(_ text: String, _ colors: LineColors, opacity: Double, fontSize: Double) -> UIImage {
		let attributes: [NSAttributedString.Key: Any] = [
			.font: UIFont.systemFont(ofSize: fontSize, weight: .bold),
			.foregroundColor: colors.foreground,
		]
		let textSize = (text as NSString).size(withAttributes: attributes)
		let size = CGSize(width: ceil(textSize.width) + 8, height: ceil(textSize.height) + 2)
		return render(size) { _ in
			colors.background.withAlphaComponent(opacity).setFill()
			UIBezierPath(roundedRect: .init(origin: .zero, size: size), cornerRadius: 4).fill()
			(text as NSString).draw(at: .init(x: 4, y: 1), withAttributes: attributes)
		}
	}

	// MARK: Desserte

	private static func call(_ colors: LineColors, _ kind: Journey.CallKind) -> UIImage {
		render(CallAnnotationView.size) { context in
			func disc(_ outline: UIColor, _ inside: UIColor) {
				context.setFillColor(outline.cgColor)
				context.fillEllipse(in: .init(x: 1.5, y: 1.5, width: 11, height: 11))
				context.setFillColor(inside.cgColor)
				context.fillEllipse(in: .init(x: 3, y: 3, width: 8, height: 8))
			}
			switch kind {
			case .regular: disc(colors.background, colors.foreground)
			case .extra: disc(.white, UIColor(hex: "CA8A04")!)
			case .skipped:
				for (color, width) in [(UIColor.white, 4.5), (UIColor(hex: Palette.brightRed)!, 2.25)] {
					context.setStrokeColor(color.cgColor)
					context.setLineWidth(width)
					context.setLineCap(.round)
					context.move(to: .init(x: 3.5, y: 3.5))
					context.addLine(to: .init(x: 10.5, y: 10.5))
					context.move(to: .init(x: 10.5, y: 3.5))
					context.addLine(to: .init(x: 3.5, y: 10.5))
					context.strokePath()
				}
			}
		}
	}

	// MARK: Arrêts

	private static func stop(_ mode: VehicleType, color: UIColor) -> UIImage {
		render(StopSign.size) { context in
			let plate = StopSign.plate
			let center = CGPoint(x: plate.midX, y: plate.midY)
			context.setLineCap(.round)
			for (stroke, width) in [(UIColor.white, 3.5), (color, 1.75)] {
				context.setStrokeColor(stroke.cgColor)
				context.setLineWidth(width)
				context.move(to: .init(x: StopSign.tip.x, y: plate.maxY - 2))
				context.addLine(to: .init(x: StopSign.tip.x, y: StopSign.tip.y - 1))
				context.strokePath()
			}
			context.saveGState()
			context.setShadow(offset: .init(width: 0, height: 0.5), blur: 2, color: UIColor.black.withAlphaComponent(0.35).cgColor)
			UIColor.white.setFill()
			UIBezierPath(roundedRect: plate, cornerRadius: 5).fill()
			context.restoreGState()
			color.setFill()
			UIBezierPath(roundedRect: plate.insetBy(dx: 1.25, dy: 1.25), cornerRadius: 4).fill()

			if mode == .subway {
				// Le « M » de `stop-icon.ts`, dont la plaque fait 18 unités de côté.
				context.translateBy(x: center.x, y: center.y)
				context.scaleBy(x: plate.width / 18, y: plate.height / 18)
				context.setStrokeColor(UIColor.white.cgColor)
				context.setLineWidth(1.9)
				context.setLineJoin(.round)
				context.addLines(between: [
					.init(x: -3.7, y: 4), .init(x: -3.7, y: -4.5), .init(x: 0, y: 2.5), .init(x: 3.7, y: -4.5), .init(x: 3.7, y: 4),
				])
				context.strokePath()
				return
			}
			let symbol =
				switch mode {
				case .rail, .tramway: "tram.fill"
				case .funicular: "cablecar.fill"
				default: "bus.fill"
				}
			let configuration = UIImage.SymbolConfiguration(pointSize: 10, weight: .bold)
			let glyph = UIImage(systemName: symbol, withConfiguration: configuration)!
				.withTintColor(.white, renderingMode: .alwaysOriginal)
			glyph.draw(at: .init(x: center.x - glyph.size.width / 2, y: center.y - glyph.size.height / 2))
		}
	}

	private static func stopName(_ name: String, badges: [StopMark.Badge], isDark: Bool) -> UIImage {
		let paragraph = NSMutableParagraphStyle()
		paragraph.lineBreakMode = .byWordWrapping
		let attributes: [NSAttributedString.Key: Any] = [
			.font: UIFont.systemFont(ofSize: 11.5, weight: .semibold), .paragraphStyle: paragraph,
		]
		let options: NSStringDrawingOptions = [.usesLineFragmentOrigin, .usesFontLeading]
		let bounds = (name as NSString).boundingRect(
			with: .init(width: 130, height: 60), options: options, attributes: attributes, context: nil)
		let badgeImages = badges.map { MarkerImage.tag($0.text, $0.colors, opacity: 1, fontSize: 9.5).image }
		let badgesWidth = badgeImages.reduce(0) { $0 + $1.size.width + 2 }
		let badgesHeight = badgeImages.map(\.size.height).max().map { $0 + 2 } ?? 0
		let size = CGSize(width: max(ceil(bounds.width), badgesWidth) + 6, height: ceil(bounds.height) + badgesHeight + 4)
		return render(size) { context in
			let rect = CGRect(x: 3, y: 2, width: ceil(bounds.width) + 1, height: ceil(bounds.height))
			func draw(_ color: UIColor) {
				(name as NSString).draw(
					with: rect, options: options, attributes: attributes.merging([.foregroundColor: color]) { $1 }, context: nil)
			}
			// Détouré pour rester lisible sur la carte.
			let outline: UIColor = isDark ? .stopSign : .white
			context.saveGState()
			context.setTextDrawingMode(.stroke)
			context.setLineWidth(3)
			context.setLineJoin(.round)
			context.setStrokeColor(outline.cgColor)
			draw(outline)
			context.restoreGState()
			draw(isDark ? UIColor(hex: "F1F4FA")! : .stopSign)
			var x = 3.0
			for image in badgeImages {
				image.draw(at: .init(x: x, y: rect.maxY + 2))
				x += image.size.width + 2
			}
		}
		.withAlignmentRectInsets(.init(top: 0, left: 0, bottom: badgesHeight, right: 0))
	}
}

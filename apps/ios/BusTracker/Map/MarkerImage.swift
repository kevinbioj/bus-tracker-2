import UIKit

/// Dessins des marqueurs, repris de `vehicles-markers-layer.tsx` et `stop-icon.ts`. Chacun est gardé en
/// cache : à l'écran, un marqueur n'est qu'une image déjà prête.
enum MarkerImage: Hashable {
	static let scale: CGFloat = 3

	case vehicle(LineColors, isSelected: Bool)
	/// Pointe tournée vers le nord, à faire pivoter autour du centre de l'image.
	case bearing(LineColors, isSelected: Bool)
	/// Lueur du véhicule sélectionné, de la couleur de sa ligne.
	case glow(LineColors)
	case tag(String, LineColors, opacity: Double)
	/// Indice de ligne, sous le nom d'un arrêt.
	case badge(String, LineColors)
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
		case .vehicle(let colors, let isSelected): Self.vehicle(colors, isSelected: isSelected)
		case .bearing(let colors, let isSelected): Self.bearing(colors, isSelected: isSelected)
		case .glow(let colors): Self.glow(colors)
		case .tag(let text, let colors, let opacity): Self.tag(text, colors, opacity: opacity, fontSize: 11, margin: 4)
		// Largeur minimale de `line-badges.ts` (24 pour un texte de 13), ramenée à la taille du texte.
		case .badge(let text, let colors): Self.tag(text, colors, opacity: 1, fontSize: 9.5, margin: 2, minimumWidth: 17.5)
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

	static let selectedScale = 1.3
	private static let glowRadius = 12.0

	/// Un véhicule sélectionné est plus gros, avec autour de lui la place de luire.
	private static func marker(_ size: CGSize, isSelected: Bool, _ draw: @escaping (CGContext) -> Void) -> UIImage {
		guard isSelected else { return render(size, draw) }
		let margin = 2 * glowRadius
		let selectedSize = CGSize(width: size.width * selectedScale + 2 * margin, height: size.height * selectedScale + 2 * margin)
		return render(selectedSize) { context in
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

	private static let disc = CGRect(origin: .zero, size: VehicleAnnotationView.dotSize).insetBy(dx: 3.25, dy: 3.25)

	private static func vehicle(_ colors: LineColors, isSelected: Bool) -> UIImage {
		marker(VehicleAnnotationView.dotSize, isSelected: isSelected) { context in
			context.setShadow(offset: .init(width: 0, height: 0.5), blur: 1.5, color: UIColor.black.withAlphaComponent(0.35).cgColor)
			context.setFillColor(colors.foreground.cgColor)
			context.fillEllipse(in: disc)
			context.setShadow(offset: .zero, blur: 0, color: nil)
			context.setFillColor(colors.background.cgColor)
			context.fillEllipse(in: disc.insetBy(dx: 2.5, dy: 2.5))
		}
	}

	private static func glow(_ colors: LineColors) -> UIImage {
		marker(VehicleAnnotationView.dotSize, isSelected: true) { glow(colors.background, in: $0) { $0.fillEllipse(in: disc) } }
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
		return marker(VehicleAnnotationView.size, isSelected: isSelected) { context in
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

	private static func tag(
		_ text: String, _ colors: LineColors, opacity: Double, fontSize: Double, margin: Double, minimumWidth: Double = 0
	) -> UIImage {
		let attributes: [NSAttributedString.Key: Any] = [
			.font: UIFont.achemine(size: fontSize, bold: true),
			.foregroundColor: colors.foreground,
		]
		let textSize = (text as NSString).size(withAttributes: attributes)
		let size = CGSize(width: max(minimumWidth, ceil(textSize.width) + 2 * margin), height: ceil(textSize.height) + 2)
		return render(size) { _ in
			colors.background.withAlphaComponent(opacity).setFill()
			UIBezierPath(roundedRect: .init(origin: .zero, size: size), cornerRadius: 4).fill()
			(text as NSString).draw(at: .init(x: (size.width - textSize.width) / 2, y: 1), withAttributes: attributes)
		}
	}

	/// Le nom complet d'une ligne peut être très long : au-delà, il est coupé.
	private static func fitted(_ text: String, fontSize: Double) -> String {
		let attributes = [NSAttributedString.Key.font: UIFont.achemine(size: fontSize, bold: true)]
		func fits(_ text: String) -> Bool { (text as NSString).size(withAttributes: attributes).width <= 80 }
		if fits(text) { return text }
		var short = text
		while short.count > 1, !fits(short + "…") { short.removeLast() }
		return short + "…"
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
			.font: UIFont.achemine(size: 11.5, bold: true), .paragraphStyle: paragraph,
		]
		let options: NSStringDrawingOptions = [.usesLineFragmentOrigin, .usesFontLeading]
		let bounds = (name as NSString).boundingRect(
			with: .init(width: 130, height: 60), options: options, attributes: attributes, context: nil)
		let badgeImages = badges.map { MarkerImage.badge(fitted($0.text, fontSize: 9.5), $0.colors).image }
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

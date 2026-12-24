import UIKit

/// Plaque sur sa hampe, dont la pointe marque l'emplacement exact de l'arrêt.
enum StopSign {
	static let size = CGSize(width: 24, height: 32)
	static let plate = CGRect(x: 2, y: 2, width: 20, height: 20)
	static let tip = CGPoint(x: 12, y: 31)
	static let plateFromTip = plate.offsetBy(dx: -tip.x, dy: -tip.y)
}

/// D'après `stop-icon.ts` et `line-badges.ts`.
enum StopDrawing: MarkerDrawing {
	case sign(VehicleType, isSelected: Bool)
	/// Nom de l'arrêt et lignes qui le desservent. Ses marges d'alignement écartent les indices de ligne.
	case name(String, badges: [StopMark.Badge], isDark: Bool)

	func draw() -> UIImage {
		switch self {
		case .sign(let mode, let isSelected): Self.sign(mode, color: isSelected ? .branding : .stopSign)
		case .name(let name, let badges, let isDark): Self.name(name, badges: badges, isDark: isDark)
		}
	}

	private static let badgeFontSize = 9.5
	/// Dans la proportion du site : 24 pour un texte de 13.
	private static let badgeMinimumWidth = 17.5

	private static func sign(_ mode: VehicleType, color: UIColor) -> UIImage {
		MarkerImage.render(StopSign.size) { context in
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

	/// Le nom complet d'une ligne peut être très long : au-delà, il est coupé.
	private static func fitted(_ text: String) -> String {
		let attributes = [NSAttributedString.Key.font: UIFont.achemine(size: badgeFontSize, bold: true)]
		func fits(_ text: String) -> Bool { (text as NSString).size(withAttributes: attributes).width <= 80 }
		if fits(text) { return text }
		var short = text
		while short.count > 1, !fits(short + "…") { short.removeLast() }
		return short + "…"
	}

	private static func name(_ name: String, badges: [StopMark.Badge], isDark: Bool) -> UIImage {
		let paragraph = NSMutableParagraphStyle()
		paragraph.lineBreakMode = .byWordWrapping
		let attributes: [NSAttributedString.Key: Any] = [
			.font: UIFont.achemine(size: 11.5, bold: true), .paragraphStyle: paragraph,
		]
		let options: NSStringDrawingOptions = [.usesLineFragmentOrigin, .usesFontLeading]
		let bounds = (name as NSString).boundingRect(
			with: .init(width: 130, height: 60), options: options, attributes: attributes, context: nil)
		let badgeImages = badges.map { badge in
			TagDrawing(text: fitted(badge.text), colors: badge.colors, fontSize: badgeFontSize, margin: 2, minimumWidth: badgeMinimumWidth).image
		}
		let badgesWidth = badgeImages.reduce(0) { $0 + $1.size.width + 2 }
		let badgesHeight = badgeImages.map(\.size.height).max().map { $0 + 2 } ?? 0
		let size = CGSize(width: max(ceil(bounds.width), badgesWidth) + 6, height: ceil(bounds.height) + badgesHeight + 4)
		return MarkerImage.render(size) { context in
			let rect = CGRect(x: 3, y: 2, width: ceil(bounds.width) + 1, height: ceil(bounds.height))
			func draw(_ color: UIColor) {
				(name as NSString).draw(
					with: rect, options: options, attributes: attributes.merging([.foregroundColor: color]) { $1 }, context: nil)
			}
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

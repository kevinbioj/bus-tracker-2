import CoreText
import SwiftUI

/// Afficheur de destination, d'après `girouette.tsx`. Tout se dessine dans l'unité de la matrice (une diode),
/// et l'état affiché ne dépend que du temps écoulé.
struct GirouetteView: View {
	let girouette: Girouette
	@State private var start = Date.now

	/// En diodes par seconde.
	private static let scrollSpeed = 50.0
	private static let staticPageDuration = 3.0

	private var dimensions: Girouette.Dimensions { girouette.dimensions ?? .init() }
	private var width: Double { dimensions.rnWidth + dimensions.destinationWidth }
	private var led: UIColor { UIColor(hex: girouette.ledColor == "YELLOW" ? "FF8000" : "F2FBFF")! }

	private var scrolls: Bool {
		girouette.routeNumber?.scroll == true
			|| girouette.pages.contains { if case .lines(let lines) = $0 { lines.contains(where: \.scroll) } else { false } }
	}

	var body: some View {
		TimelineView(.animation(minimumInterval: scrolls ? 1 / 60 : 0.25)) { timeline in
			Canvas { context, size in
				context.withCGContext { context in
					context.scaleBy(x: size.width / width, y: size.width / width)
					draw(in: context, elapsed: max(0, timeline.date.timeIntervalSince(start)))
				}
			}
		}
		.aspectRatio(width / dimensions.height, contentMode: .fit)
		.accessibilityElement()
		.accessibilityLabel(accessibilityText)
	}

	private var accessibilityText: String {
		let pages = girouette.pages.map { page in
			if case .lines(let lines) = page { lines.map(\.text).joined(separator: " ") } else { "" }
		}
		return ([girouette.routeNumber?.text ?? ""] + pages).joined(separator: " ")
	}

	// MARK: Dessin

	private func draw(in context: CGContext, elapsed: Double) {
		let routeNumberArea = CGRect(x: 0, y: 0, width: dimensions.rnWidth, height: dimensions.height)
		let pagesArea = CGRect(x: dimensions.rnWidth, y: 0, width: dimensions.destinationWidth, height: dimensions.height)
		context.setFillColor(UIColor.girouettePane.cgColor)
		context.fill(routeNumberArea.union(pagesArea))

		if let routeNumber = girouette.routeNumber, dimensions.rnWidth > 0 {
			context.saveGState()
			context.clip(to: routeNumberArea)
			draw(routeNumber, in: routeNumberArea, of: context, elapsed: elapsed)
			context.restoreGState()
		}
		context.saveGState()
		context.clip(to: pagesArea)
		drawPages(in: pagesArea, of: context, elapsed: elapsed)
		context.restoreGState()
	}

	private func isLit(flashing: Bool, _ elapsed: Double) -> Bool {
		!flashing || elapsed.truncatingRemainder(dividingBy: 1.25) < 0.625
	}

	private func draw(_ routeNumber: Girouette.RouteNumber, in area: CGRect, of context: CGContext, elapsed: Double) {
		context.setFillColor((UIColor(hex: routeNumber.backgroundColor) ?? .girouettePane).cgColor)
		// Le demi-fond alterne avec le fond plein ; il se colore du côté opposé à celui qui le nomme.
		if let half = routeNumber.halfPattern, elapsed.truncatingRemainder(dividingBy: 3) >= 1.5 {
			let corners: [String: CGPoint] = [
				"tl": .zero, "tr": .init(x: area.maxX, y: 0), "bl": .init(x: 0, y: area.maxY), "br": .init(x: area.maxX, y: area.maxY),
			]
			if let excluded = corners[half] {
				context.addLines(between: corners.values.filter { $0 != excluded })
				context.fillPath()
			}
		} else {
			context.fill(area)
		}
		guard isLit(flashing: routeNumber.flash, elapsed) else { return }
		if let bitmap = routeNumber.bitmap {
			draw(bitmap, at: area.origin, of: context)
			return
		}

		let font = LedFont.named(routeNumber.font, fallback: "1513B3E1")
		let outline = UIColor(hex: routeNumber.outlineColor)
		let text = LedText(
			content: routeNumber.text, font: font,
			spacing: (routeNumber.spacing ?? font.spacing) + (routeNumber.outlineColor == nil ? 0 : font.outlineSpacing),
			color: UIColor(hex: routeNumber.textColor) ?? led, outline: outline)
		text.draw(
			in: .init(x: area.minX, y: area.midY - font.height / 2, width: area.width, height: font.height), of: context,
			scrolled: routeNumber.scroll ? elapsed * Self.scrollSpeed / 2 : nil)
	}

	private func drawPages(in area: CGRect, of context: CGContext, elapsed: Double) {
		let pages = girouette.pages.map { page in
			switch page {
			case .bitmap: (page: page, texts: [LedText]())
			case .lines(let lines): (page: page, texts: lines.map { text(for: $0, isAlone: lines.count == 1) })
			}
		}
		guard !pages.isEmpty else { return }

		// Une page reste affichée au moins le temps que sa ligne la plus longue ait défilé en entier.
		let durations = pages.map { page, texts in
			guard case .lines(let lines) = page else { return Self.staticPageDuration }
			let scrolls = zip(lines, texts).filter(\.0.scroll).map { (area.width + $1.width) / Self.scrollSpeed }
			return max(Self.staticPageDuration, scrolls.max() ?? 0)
		}
		var time = pages.count > 1 ? elapsed.truncatingRemainder(dividingBy: durations.reduce(0, +)) : elapsed
		var index = 0
		while index < pages.count - 1, time >= durations[index] {
			time -= durations[index]
			index += 1
		}

		switch pages[index].page {
		case .bitmap(let bitmap, let flash):
			if isLit(flashing: flash, elapsed) { draw(bitmap, at: area.origin, of: context) }
		case .lines(let lines):
			for (position, (line, text)) in zip(lines, pages[index].texts).enumerated() where isLit(flashing: line.flash, elapsed) {
				let free = area.height - text.font.height
				let y = lines.count == 1 ? free / 2 : free * Double(position) / Double(lines.count - 1)
				let rect = CGRect(x: area.minX, y: y, width: area.width, height: text.font.height)
				if line.inverted {
					context.setFillColor(UIColor.white.cgColor)
					context.fill(rect)
				}
				text.draw(in: rect, of: context, scrolled: line.scroll ? time * Self.scrollSpeed : nil)
			}
		}
	}

	private func text(for line: Girouette.TextLine, isAlone: Bool) -> LedText {
		let font = LedFont.named(line.font, fallback: isAlone ? "1513B3E1" : "0808B2E1")
		return .init(content: line.text, font: font, spacing: line.spacing ?? font.spacing, color: line.inverted ? .black : led)
	}

	private func draw(_ bitmap: Girouette.Bitmap, at origin: CGPoint, of context: CGContext) {
		let digits = Array("0123456789abcdefghijklmnopqrstuvwxyz")
		let palette = bitmap.palette.map { ($0 == "led" ? led : UIColor(hex: $0) ?? led).cgColor }
		// Sans ce débord, l'arrondi au pixel laisserait un quadrillage entre les diodes.
		let side = 1.05
		for (y, row) in bitmap.rows.enumerated() {
			for (x, digit) in row.enumerated() {
				guard digit != ".", let index = digits.firstIndex(of: digit), palette.indices.contains(index) else { continue }
				context.setFillColor(palette[index])
				context.fill(.init(x: origin.x + Double(x), y: origin.y + Double(y), width: side, height: side))
			}
		}
	}
}

private struct LedText {
	let content: String
	let font: LedFont
	let spacing: Double
	let color: UIColor
	var outline: UIColor?

	/// Le saut de ligne est saisi littéralement, « \n », par les contributeurs.
	private var rows: [String] { content.components(separatedBy: "\\n") }

	var width: Double { rows.map { Self.width(of: line($0, color: color)) }.max() ?? 0 }

	private static func width(of line: CTLine) -> Double { CTLineGetTypographicBounds(line, nil, nil, nil) }

	private func line(_ row: String, color: UIColor) -> CTLine {
		CTLineCreateWithAttributedString(
			NSAttributedString(
				string: row,
				attributes: [
					.init(kCTFontAttributeName as String): font.font,
					.init(kCTKernAttributeName as String): spacing,
					.init(kCTForegroundColorAttributeName as String): color.cgColor,
				]))
	}

	/// Centré, ou décalé de `scrolled` depuis le bord droit quand il défile.
	func draw(in rect: CGRect, of context: CGContext, scrolled: Double?) {
		let (ascent, descent) = (CTFontGetAscent(font.font), CTFontGetDescent(font.font))
		let rows = rows
		for (index, row) in rows.enumerated() {
			let text = line(row, color: color)
			let width = Self.width(of: text)
			let x =
				if let scrolled { rect.maxX - scrolled.truncatingRemainder(dividingBy: rect.width + width) }
				else { rect.minX + spacing + (rect.width - spacing - width) / 2 }
			let top = rect.minY + (Double(index) - Double(rows.count - 1) / 2) * font.height
			let baseline = top + (font.height - (ascent + descent)) / 2 + ascent

			func stamp(_ line: CTLine, dx: Double = 0, dy: Double = 0) {
				context.saveGState()
				context.translateBy(x: x + dx, y: baseline + dy)
				context.scaleBy(x: 1, y: -1)
				context.textPosition = .zero
				CTLineDraw(line, context)
				context.restoreGState()
			}
			if let outline {
				let shadow = line(row, color: outline)
				for (dx, dy) in [(1.0, 0.0), (-1, 0), (0, 1), (0, -1)] { stamp(shadow, dx: dx, dy: dy) }
			}
			stamp(text)
		}
	}
}

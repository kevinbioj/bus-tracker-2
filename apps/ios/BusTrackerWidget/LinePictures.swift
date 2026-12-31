import UIKit

nonisolated enum LinePictures {
	static func load(_ lines: some Sequence<Line>, fitting bounds: CGSize) async -> [Int: UIImage] {
		var pictures: [Int: UIImage] = [:]
		var missing: Set<String> = []
		for line in lines {
			guard let href = line.cartridgeHref else { continue }
			guard let image = UIImage(contentsOfFile: SharedImages.file(for: href).path(percentEncoded: false)) else {
				missing.insert(href)
				continue
			}
			pictures[line.id] = await image.byPreparingThumbnail(ofSize: thumbnailSize(of: image, fitting: bounds))
		}
		if !missing.isSubset(of: SharedImages.wanted) { SharedImages.wanted.formUnion(missing) }
		return pictures
	}

	static func picture(_ href: String, fitting bounds: CGSize) -> UIImage? {
		guard let image = UIImage(contentsOfFile: SharedImages.file(for: href).path(percentEncoded: false)) else {
			if !SharedImages.wanted.contains(href) { SharedImages.wanted.insert(href) }
			return nil
		}
		return image.preparingThumbnail(of: thumbnailSize(of: image, fitting: bounds))
	}

	private static func thumbnailSize(of image: UIImage, fitting bounds: CGSize) -> CGSize {
		let scale = min(bounds.width / image.size.width, bounds.height / image.size.height) * 3
		return .init(width: image.size.width * scale, height: image.size.height * scale)
	}

	static func icons(for lines: [Line]) async -> [Int: Data] {
		// Pas plus grand qu'elles ne les affichent : l'écran de réglage d'iOS s'arrête s'il manque de mémoire.
		let pictures = await load(lines, fitting: .init(width: 30, height: 30))
		return await MainActor.run {
			lines.reduce(into: [:]) { icons, line in
				icons[line.id] = squared(pictures[line.id] ?? pill(line))
			}
		}
	}

	/// Leur vignette est carrée : un pictogramme large y serait rogné.
	private static func squared(_ image: UIImage) -> Data {
		let side = max(image.size.width, image.size.height)
		let format = UIGraphicsImageRendererFormat()
		format.scale = image.scale
		return UIGraphicsImageRenderer(size: .init(width: side, height: side), format: format).pngData { _ in
			image.draw(at: .init(x: (side - image.size.width) / 2, y: (side - image.size.height) / 2))
		}
	}

	/// La même que sur la carte, à côté des arrêts. Pas de `ImageRenderer` ici : il charge le pilote graphique de l'iPhone dans
	/// l'extension, qu'on soupçonne de s'arrêter à ce moment-là sur certains modèles.
	@MainActor private static func pill(_ line: Line) -> UIImage {
		TagDrawing.line(line.shortNumber, colors: line.colors, maximumTextWidth: 32).draw()
	}
}

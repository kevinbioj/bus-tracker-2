import UIKit

/// Images converties par l'app (`ImageStore`), à la portée de ses widgets : la plupart sont des SVG, et une extension n'a
/// pas droit à WebKit pour les convertir.
nonisolated enum SharedImages {
	private static let wantedKey = "wanted-images"

	private static let directory: URL = {
		let directory = AppGroup.caches.appending(path: "images")
		try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
		return directory
	}()

	static func file(for href: String) -> URL { directory.appending(path: href.digest) }
	static func contains(_ href: String) -> Bool { FileManager.default.fileExists(atPath: file(for: href).path(percentEncoded: false)) }

	static func image(for href: String) -> UIImage? {
		if let image = UIImage(contentsOfFile: file(for: href).path(percentEncoded: false)) { return image }
		if !wanted.contains(href) { wanted.insert(href) }
		return nil
	}

	static var wanted: Set<String> {
		get { AppGroup.read(wantedKey) ?? [] }
		set { AppGroup.write(newValue, wantedKey) }
	}
}

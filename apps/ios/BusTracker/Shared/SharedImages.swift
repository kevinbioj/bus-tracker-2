import Foundation

/// Images converties par l'app (`ImageStore`), à la portée de ses widgets : la plupart sont des SVG, et une extension n'a
/// pas droit à WebKit pour les convertir.
nonisolated enum SharedImages {
	private static let wantedKey = "wanted-images"

	private static let directory: URL = {
		let container = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: AppGroup.identifier)
		let directory = (container?.appending(path: "Library/Caches") ?? .cachesDirectory).appending(path: "images")
		try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
		return directory
	}()

	static func file(for href: String) -> URL { directory.appending(path: href.digest) }
	static func contains(_ href: String) -> Bool { FileManager.default.fileExists(atPath: file(for: href).path(percentEncoded: false)) }

	/// Celles qui ont manqué à un widget, et que l'app convertira à sa prochaine ouverture.
	static var wanted: Set<String> {
		get { Set(AppGroup.defaults?.stringArray(forKey: wantedKey) ?? []) }
		set { AppGroup.defaults?.set(Array(newValue), forKey: wantedKey) }
	}
}

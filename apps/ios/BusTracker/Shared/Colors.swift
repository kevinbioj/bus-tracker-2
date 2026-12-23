import SwiftUI

nonisolated extension UIColor {
	static let branding = UIColor(hex: "8B1A4B")!
	/// Noir des lignes sans couleur.
	static let ink = UIColor(hex: "18181B")!
	/// Bleu nuit des arrêts et de leur nom.
	static let stopSign = UIColor(hex: "1E2A4A")!
	/// Noir d'une girouette éteinte.
	static let girouettePane = UIColor(hex: "1D1D1B")!

	convenience init?(hex: String?) {
		guard var hex else { return nil }
		if hex.hasPrefix("#") { hex.removeFirst() }
		if hex.count == 3 { hex = hex.map { "\($0)\($0)" }.joined() }
		guard hex.count == 6, let value = UInt32(hex, radix: 16) else { return nil }
		self.init(
			red: CGFloat(value >> 16 & 0xFF) / 255,
			green: CGFloat(value >> 8 & 0xFF) / 255,
			blue: CGFloat(value & 0xFF) / 255,
			alpha: 1
		)
	}
}

/// Couleurs d'une ligne : le fond de son indice, et ce qui s'écrit dessus.
nonisolated struct LineColors: Hashable, Sendable {
	var fill: String?
	var text: String?

	var background: UIColor { UIColor(hex: fill) ?? .ink }
	var foreground: UIColor { UIColor(hex: text) ?? .white }
}

nonisolated enum Palette {
	static let green = "15803D"
	static let orange = "C2410C"
	static let red = "B91C1C"
	static let brightRed = "EF4444"
}

extension Color {
	static let branding = Color(uiColor: .branding)
	static let girouettePane = Color(uiColor: .girouettePane)
	static let onTime = adaptive(light: Palette.green, dark: "22C55E")
	static let cancelled = adaptive(light: Palette.red, dark: Palette.brightRed)
	static let extraCall = adaptive(light: "A16207", dark: "EAB308")
	static let doubtful = adaptive(light: Palette.orange, dark: "F97316")

	init(hex: String) { self.init(uiColor: UIColor(hex: hex)!) }

	private static func adaptive(light: String, dark: String) -> Color {
		Color(uiColor: .init { UIColor(hex: $0.userInterfaceStyle == .dark ? dark : light)! })
	}
}

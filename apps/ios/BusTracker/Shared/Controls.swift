import SwiftUI

enum Symbol {
	static let wheelchair = "figure.roll"
	static let locate = "location.magnifyingglass"
}

struct Chip: View {
	enum Tone {
		case neutral, green, orange, red, sky, amber

		var background: Color {
			switch self {
			case .neutral: Color(.tertiarySystemFill)
			case .green: Color(hex: Palette.green)
			case .orange: Color(hex: Palette.orange)
			case .red: Color(hex: Palette.red)
			case .sky: Color(hex: "0369A1")
			case .amber: Color(hex: "D97706")
			}
		}

		var foreground: Color { self == .neutral ? .primary : .white }

		init(availability: Bool?) { self = availability.map { $0 ? .sky : .red } ?? .neutral }
	}

	var symbol: String?
	let text: String
	var tone = Tone.neutral

	var body: some View {
		HStack(spacing: 4) {
			if let symbol { Image(systemName: symbol).font(.caption) }
			Text(text).font(.achemine(.footnote, bold: true)).lineLimit(1)
		}
		.padding(.horizontal, 8)
		.frame(height: 26)
		.foregroundStyle(tone.foreground)
		.background(tone.background, in: .rect(cornerRadius: 7))
		.fixedSize()
	}
}

struct PlatformBadge: View {
	let code: String

	var body: some View {
		Text(code)
			.font(.achemine(.caption, bold: true))
			.padding(.horizontal, 5)
			.frame(minWidth: 18, minHeight: 18)
			.foregroundStyle(Color(.systemBackground))
			// `.primary` prendrait la translucidité d'une feuille en verre, et la pastille s'y grise.
			.background(Color(.label).opacity(0.85), in: .rect(cornerRadius: 4))
			.accessibilityLabel("Quai \(code)")
	}
}

struct RealtimeMark: View {
	var body: some View {
		Image(systemName: "dot.radiowaves.up.forward")
			.font(.system(size: 9, weight: .bold))
			// Les ondes partent de l'heure, à droite, comme sur la version web.
			.scaleEffect(x: -1)
			.accessibilityLabel("Temps réel")
	}
}

extension View {
	/// `navigationSubtitle` impose la police du système, au titre comme au sous-titre.
	func navigationTitle(_ title: String, subtitle: String, platform: String? = nil) -> some View {
		navigationTitle(title).toolbar {
			ToolbarItem(placement: .principal) {
				NavigationHeading(
					title: Text(title), subtitle: subtitle.isEmpty ? nil : Text(subtitle).foregroundStyle(.secondary), platform: platform)
			}
		}
	}
}

struct NavigationHeading: View {
	let title: Text
	let subtitle: Text?
	var platform: String?

	var body: some View {
		VStack(spacing: 0) {
			HStack(spacing: 6) {
				title.font(.achemine(.headline, bold: true))
				if let platform { PlatformBadge(code: platform).fixedSize() }
			}
			if let subtitle { subtitle.font(.achemine(.caption)) }
		}
		.lineLimit(1)
	}
}

struct CloseButton: View {
	let action: () -> Void

	var body: some View { Button("Fermer", systemImage: "xmark", action: action) }
}

extension View {
	func dismissButton() -> some View { modifier(DismissButton()) }
}

private struct DismissButton: ViewModifier {
	@Environment(\.dismiss) private var dismiss

	func body(content: Content) -> some View {
		content.toolbar { ToolbarItem(placement: .topBarTrailing) { CloseButton { dismiss() } } }
	}
}

struct HalfSheet<Content: View>: View {
	let title: String
	@ViewBuilder let content: Content

	var body: some View {
		NavigationStack {
			content
				.navigationTitle(title)
				.navigationBarTitleDisplayMode(.inline)
				.dismissButton()
		}
		.presentationDetents([.medium, .large])
	}
}

struct LoadingRow: View {
	var body: some View { ProgressView().frame(maxWidth: .infinity).listRowSeparator(.hidden) }
}

struct EmptyRow: View {
	let text: String

	init(_ text: String) { self.text = text }

	var body: some View { Text(text).foregroundStyle(.secondary).listRowSeparator(.hidden) }
}

struct ActionButton: View {
	let title: String
	let symbol: String
	var isOn = false
	let action: () -> Void

	var body: some View {
		Button(action: action) {
			Label(title, systemImage: symbol)
				.font(.achemine(.subheadline, bold: true))
				.lineLimit(1)
				.minimumScaleFactor(0.8)
				.frame(maxWidth: .infinity, minHeight: 40)
				.foregroundStyle(isOn ? Color.white : .accentColor)
				.background(isOn ? Color.branding : .accentColor.opacity(0.12), in: .capsule)
		}
		.buttonStyle(.plain)
		.sensoryFeedback(.selection, trigger: isOn)
	}
}

extension Binding {
	func contains<Element>(_ element: Element) -> Binding<Bool> where Value == Set<Element> {
		.init(
			get: { wrappedValue.contains(element) },
			set: { if $0 { wrappedValue.insert(element) } else { wrappedValue.remove(element) } })
	}
}

import SwiftUI

enum Symbol {
	static let wheelchair = "figure.roll"
	static let locate = "location.magnifyingglass"
}

struct Chip: View {
	enum Tone {
		case neutral, green, orange, red, sky, amber, branding

		var background: Color {
			switch self {
			case .neutral: Color(.tertiarySystemFill)
			case .green: Color(hex: Palette.green)
			case .orange: Color(hex: Palette.orange)
			case .red: Color(hex: Palette.red)
			case .sky: Color(hex: "0369A1")
			case .amber: Color(hex: "D97706")
			case .branding: .branding
			}
		}

		var foreground: Color { self == .neutral ? .primary : .white }

		init(availability: Bool?) { self = availability.map { $0 ? .sky : .red } ?? .neutral }
	}

	static let minimumSize: CGFloat = 28

	var symbol: String?
	var text: String?
	var tone = Tone.neutral
	var shape = AnyShape(.capsule)

	var body: some View {
		HStack(spacing: 5) {
			if let symbol { Image(systemName: symbol).font(.system(size: 13, weight: .semibold)) }
			if let text { Text(text).font(.achemine(.footnote, bold: true)).lineLimit(1).transition(.opacity) }
		}
		.fixedSize()
		.chip(tone, isStretched: text != nil, shape: shape)
	}
}

extension View {
	func chip(_ tone: Chip.Tone, isStretched: Bool, padding: CGFloat = 10, shape: AnyShape = .init(.capsule)) -> some View {
		self.padding(.horizontal, isStretched ? padding : 0)
			.frame(minWidth: Chip.minimumSize, minHeight: Chip.minimumSize)
			.foregroundStyle(tone.foreground)
			.background(tone.background, in: shape)
	}
}

extension View {
	/// `navigationSubtitle` impose la police du système, au titre comme au sous-titre.
	func navigationTitle(_ title: String, subtitle: String?) -> some View {
		navigationTitle(title).toolbar {
			ToolbarItem(placement: .principal) {
				NavigationHeading(title: Text(title), subtitle: subtitle.map { Text($0).foregroundStyle(.secondary) }) {}
			}
		}
	}
}

struct NavigationHeading<Badge: View>: View {
	let title: Text
	var subtitle: Text?
	var isAlone = false
	@ViewBuilder let badge: Badge

	var body: some View {
		VStack(spacing: 0) {
			HStack(spacing: 6) {
				if isAlone {
					ViewThatFits(in: .horizontal) {
						title.font(.achemine(.title2, bold: true))
						title.font(.achemine(.title3, bold: true))
						scalable.lineLimit(2).multilineTextAlignment(.center)
					}
				} else {
					scalable
				}
				badge
			}
			if let subtitle { subtitle.font(.achemine(.caption)) }
		}
		.lineLimit(1)
	}

	private var scalable: some View {
		title.font(.achemine(.headline, bold: true)).minimumScaleFactor(0.7)
			// La barre propose trop peu de hauteur, ce qui réduirait le titre même quand la largeur suffit.
			.fixedSize(horizontal: false, vertical: true)
	}
}

extension View {
	func rasterized(scale: CGFloat) -> UIImage? {
		let renderer = ImageRenderer(content: self)
		renderer.scale = scale
		return renderer.uiImage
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
	let title: LocalizedStringKey
	@ViewBuilder let content: Content

	var body: some View {
		NavigationStack {
			content
				// La feuille hérite sinon du style de la liste qui l'ouvre.
				.listStyle(.insetGrouped)
				// Sous un titre déjà détaché, la marge d'une liste groupée laisserait un trou.
				.contentMargins(.top, 8, for: .scrollContent)
				.navigationTitle(title)
				.navigationBarTitleDisplayMode(.inline)
				.dismissButton()
		}
		.presentationDetents([.medium, .large])
	}
}

extension View {
	/// Les marges des côtés restent celles de la liste, pour s'aligner sur ses titres : à côté d'une barre verticale, elle n'en a pas.
	func cardRow(gap: CGFloat = 6) -> some View {
		listRowInsets(.vertical, gap / 2).listRowSeparator(.hidden).listRowBackground(Color.clear)
	}
}

struct LoadingRow: View {
	var body: some View { ProgressView().frame(maxWidth: .infinity).listRowSeparator(.hidden) }
}

struct EmptyRow: View {
	let text: LocalizedStringKey

	init(_ text: LocalizedStringKey) { self.text = text }

	var body: some View { Text(text).foregroundStyle(.secondary).listRowSeparator(.hidden) }
}

struct BottomButton: View {
	let title: LocalizedStringKey
	let action: () -> Void

	var body: some View {
		Button(action: action) { WideLabel(title: title) }
			.buttonStyle(.glassProminent)
			.tint(.branding)
			.padding(.horizontal, 20)
			.padding(.bottom, 8)
	}
}

struct WideLabel: View {
	let title: LocalizedStringKey

	var body: some View { Text(title).font(.achemine(.headline, bold: true)).frame(maxWidth: .infinity, minHeight: 34) }
}

struct ActionButton: View {
	let title: LocalizedStringKey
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

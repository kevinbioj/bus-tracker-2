import SwiftUI

/// Réseau ou ligne cité par un contributeur sous la forme `{{line:4}}` : voir `embeds.ts`.
nonisolated enum Embed: Hashable {
	case network(Int)
	case line(Int)
}

nonisolated private enum RichTextPart {
	case text(String)
	case embed(Embed)

	static func parts(of html: String) -> [RichTextPart] {
		let text = html.plainText
		var parts: [RichTextPart] = []
		var end = text.startIndex
		for match in text.matches(of: /\{\{\s*(network|line)\s*:\s*(\d+)\s*\}\}/) {
			guard let id = Int(match.2) else { continue }
			parts.append(.text(String(text[end..<match.range.lowerBound])))
			parts.append(.embed(match.1 == "line" ? .line(id) : .network(id)))
			end = match.range.upperBound
		}
		return parts + [.text(String(text[end...]))]
	}
}

struct RichText: View {
	private struct Subject: Equatable {
		var networks: [Network] = []
		var lines: [Line] = []
		let height: CGFloat
		let colorScheme: ColorScheme
	}

	private let parts: [RichTextPart]
	@Environment(AppModel.self) private var model
	@Environment(\.colorScheme) private var colorScheme
	@Environment(\.displayScale) private var displayScale
	@ScaledMetric(relativeTo: .callout) private var height = 22.0
	@State private var pictures: [Embed: UIImage] = [:]

	init(html: String) { parts = RichTextPart.parts(of: html) }

	private var embeds: [Embed] { parts.compactMap { if case .embed(let embed) = $0 { embed } else { nil } } }

	private var subject: Subject {
		var subject = Subject(height: height, colorScheme: colorScheme)
		for embed in Set(embeds) {
			switch embed {
			case .network(let id): if let network = model.catalog.network(id) { subject.networks.append(network) }
			case .line(let id): if let line = model.catalog.line(id) { subject.lines.append(line) }
			}
		}
		subject.networks.sort { $0.id < $1.id }
		subject.lines.sort { $0.id < $1.id }
		return subject
	}

	var body: some View {
		let subject = subject
		text
			.font(.achemine(.callout))
			.accessibilityLabel(spokenText)
			.onAppear { model.catalog.ensureLines(embeds.compactMap { if case .line(let id) = $0 { id } else { nil } }) }
			.task(id: subject) { await draw(subject) }
	}

	private var text: Text {
		parts.reduce(Text(verbatim: "")) { text, part in
			switch part {
			case .text(let string): Text("\(text)\(Text(verbatim: string))")
			case .embed(let embed):
				if let picture = pictures[embed] {
					// Posée sur la ligne de base, l'image dépasserait du texte par le haut seulement.
					Text("\(text)\(Text(Image(uiImage: picture)).baselineOffset(-height / 4))")
				} else {
					Text("\(text)\(Text(verbatim: name(of: embed)).font(.achemine(.callout, bold: true)))")
				}
			}
		}
	}

	private var spokenText: String {
		parts.map { part in
			switch part {
			case .text(let string): string
			case .embed(let embed): name(of: embed)
			}
		}
		.joined()
	}

	private func name(of embed: Embed) -> String {
		switch embed {
		case .network(let id): model.catalog.network(id)?.name ?? "du réseau"
		case .line(let id): model.catalog.line(id)?.number ?? "de la ligne"
		}
	}

	/// Un texte n'accepte que des images : les pastilles, qui sont des vues, y sont dessinées à l'avance.
	private func draw(_ subject: Subject) async {
		await withTaskGroup { group in
			for network in subject.networks {
				guard let href = network.logoHref(in: subject.colorScheme) else { continue }
				group.addTask { @MainActor in
					guard await ImageStore.shared.image(href) != nil else { return }
					let logo = NetworkLogo(network: network)
						.frame(maxWidth: 88).frame(height: subject.height).fixedSize(horizontal: true, vertical: false)
					pictures[.network(network.id)] = render(logo.environment(\.colorScheme, subject.colorScheme))
				}
			}
			for line in subject.lines {
				group.addTask { @MainActor in
					if let href = line.cartridgeHref { _ = await ImageStore.shared.image(href) }
					pictures[.line(line.id)] = render(LineBadge(line: line, height: subject.height))
				}
			}
		}
	}

	private func render(_ view: some View) -> UIImage? {
		let renderer = ImageRenderer(content: view)
		renderer.scale = displayScale
		return renderer.uiImage
	}
}

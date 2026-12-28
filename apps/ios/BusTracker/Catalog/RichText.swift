import SwiftUI

/// Réseau ou ligne cité par un contributeur sous la forme `{{line:4}}` : voir `embeds.ts`.
nonisolated enum Embed: Hashable {
	case network(Int)
	case line(Int)
}

private enum RichTextPart {
	case text(AttributedString)
	case embed(Embed)
}

/// Paragraphe ou élément de liste.
private struct RichTextBlock {
	/// Puce ou numéro, sur le premier paragraphe d'un élément de liste.
	let marker: String?
	let depth: Int
	let parts: [RichTextPart]

	var embeds: [Embed] { parts.compactMap { if case .embed(let embed) = $0 { embed } else { nil } } }
}

/// Lit ce que produit l'éditeur du site (`rich-text-editor.tsx`) : paragraphes, listes, gras, italique, souligné et
/// liens. Des autres balises, seul le texte est gardé.
private struct RichTextParser {
	private struct Items {
		let isOrdered: Bool
		var next: Int
	}

	private var blocks: [RichTextBlock] = []
	private var parts: [RichTextPart] = []
	private var marker: String?
	private var lists: [Items] = []
	private var styles: [String] = []
	private var link: URL?

	static func blocks(of html: String) -> [RichTextBlock] {
		var parser = RichTextParser()
		for match in html.matches(of: #/<(/?)([A-Za-z][A-Za-z0-9]*)([^>]*)>|<[^>]*>|[^<]+/#) {
			if let name = match.2 {
				let isClosing = match.1?.isEmpty == false
				parser.read(tag: name.lowercased(), isClosing: isClosing, attributes: match.3 ?? "")
			} else if !match.0.hasPrefix("<") {
				parser.read(text: String(match.0))
			}
		}
		parser.endBlock()
		return parser.blocks
	}

	private mutating func read(tag: String, isClosing: Bool, attributes: Substring) {
		switch tag {
		case "br": append("\n")
		case "a": link = isClosing ? nil : attributes.firstMatch(of: /href="([^"]*)"/).flatMap { URL(string: String($0.1).decodingEntities) }
		case "strong", "b", "em", "i", "u":
			if !isClosing { styles.append(tag) } else if let index = styles.lastIndex(of: tag) { styles.remove(at: index) }
		case "ul", "ol":
			endBlock()
			if isClosing {
				_ = lists.popLast()
			} else {
				let start = attributes.firstMatch(of: /start="(\d+)"/).flatMap { Int($0.1) }
				lists.append(Items(isOrdered: tag == "ol", next: start ?? 1))
			}
		case "li":
			endBlock()
			marker = nil
			guard !isClosing, let list = lists.last else { return }
			marker = list.isOrdered ? "\(list.next)." : "•"
			lists[lists.count - 1].next += 1
		case "p", "div", "h1", "h2", "h3", "h4", "h5", "h6": endBlock()
		default: break
		}
	}

	private mutating func read(text html: String) {
		// Un retour à la ligne du code HTML n'est qu'une espace.
		let text = html.replacing(/[ \t\r\n]+/, with: " ").decodingEntities
		var end = text.startIndex
		for match in text.matches(of: /\{\{\s*(network|line)\s*:\s*(\d+)\s*\}\}/) {
			guard let id = Int(match.2) else { continue }
			append(String(text[end..<match.range.lowerBound]))
			parts.append(.embed(match.1 == "line" ? .line(id) : .network(id)))
			end = match.range.upperBound
		}
		append(String(text[end...]))
	}

	private mutating func append(_ string: String) {
		let string = parts.isEmpty ? String(string.trimmingPrefix(while: \.isWhitespace)) : string
		guard !string.isEmpty else { return }
		var text = AttributedString(string)
		let font = Font.achemine(.callout, bold: styles.contains { $0 == "strong" || $0 == "b" })
		text.font = styles.contains { $0 == "em" || $0 == "i" } ? font.italic() : font
		if link != nil || styles.contains("u") { text.underlineStyle = .single }
		text.link = link
		if case .text(let previous) = parts.last {
			parts[parts.count - 1] = .text(previous + text)
		} else {
			parts.append(.text(text))
		}
	}

	/// Un paragraphe vide ne laisse pas de trace, comme sur le site.
	private mutating func endBlock() {
		if case .text(var text) = parts.last {
			while text.characters.last?.isWhitespace == true { text.characters.removeLast() }
			parts.removeLast()
			if !text.characters.isEmpty { parts.append(.text(text)) }
		}
		guard !parts.isEmpty else { return }
		blocks.append(RichTextBlock(marker: marker, depth: lists.count, parts: parts))
		parts = []
		marker = nil
	}
}

/// Texte d'un contributeur, où logos de réseaux et pictogrammes de lignes prennent la place de leurs citations.
struct RichText: View {
	private struct Subject: Equatable {
		var networks: [Network] = []
		var lines: [Line] = []
		let height: CGFloat
		let colorScheme: ColorScheme
	}

	private let blocks: [RichTextBlock]
	@Environment(AppModel.self) private var model
	@Environment(\.colorScheme) private var colorScheme
	@Environment(\.displayScale) private var displayScale
	@ScaledMetric(relativeTo: .callout) private var height = 22.0
	@ScaledMetric(relativeTo: .callout) private var indent = 18.0
	@State private var pictures: [Embed: UIImage] = [:]

	init(html: String) { blocks = RichTextParser.blocks(of: html) }

	private var embeds: [Embed] { blocks.flatMap(\.embeds) }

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
		VStack(alignment: .leading, spacing: 8) {
			ForEach(blocks.indices, id: \.self) { index in
				let block = blocks[index]
				if block.depth == 0 {
					paragraph(block)
				} else {
					HStack(alignment: .firstTextBaseline, spacing: 0) {
						Text(verbatim: block.marker ?? "").frame(minWidth: indent, alignment: .leading)
						paragraph(block)
					}
					.padding(.leading, indent * CGFloat(block.depth - 1))
				}
			}
		}
		.font(.achemine(.callout))
		.onAppear { model.catalog.ensureLines(embeds.compactMap { if case .line(let id) = $0 { id } else { nil } }) }
		.task(id: subject) { await draw(subject) }
	}

	@ViewBuilder
	private func paragraph(_ block: RichTextBlock) -> some View {
		let text = text(of: block).fixedSize(horizontal: false, vertical: true)
		// Une étiquette masquerait les liens à VoiceOver : elle ne sert qu'à nommer les images.
		if block.embeds.isEmpty { text } else { text.accessibilityLabel(spokenText(of: block)) }
	}

	private func text(of block: RichTextBlock) -> Text {
		if block.parts.count == 1, case .text(let string) = block.parts[0] { return Text(string) }
		return block.parts.reduce(Text(verbatim: "")) { text, part in
			switch part {
			case .text(let string): Text("\(text)\(Text(string))")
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

	private func spokenText(of block: RichTextBlock) -> String {
		block.parts.map { part in
			switch part {
			case .text(let string): String(string.characters)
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

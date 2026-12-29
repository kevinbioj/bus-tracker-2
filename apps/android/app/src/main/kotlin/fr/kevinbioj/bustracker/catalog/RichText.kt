package fr.kevinbioj.bustracker.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.support.decodingEntities
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.rememberRemoteImage
import fr.kevinbioj.bustracker.ui.scheme

/** Morceau du texte d'un contributeur, qui cite réseaux et lignes sous la forme `{{line:4}}` : voir `embeds.ts`. */
sealed interface RichTextPart {
	data class Words(
		val text: String,
		val isBold: Boolean = false,
		val isItalic: Boolean = false,
		val isUnderlined: Boolean = false,
		val link: String? = null,
	) : RichTextPart
	data class NetworkEmbed(val id: Int) : RichTextPart
	data class LineEmbed(val id: Int) : RichTextPart
}

/** Paragraphe ou élément de liste. La puce ou le numéro ne marque que le premier paragraphe d'un élément. */
data class RichTextBlock(val parts: List<RichTextPart>, val marker: String? = null, val depth: Int = 0)

private val embeds = Regex("\\{\\{\\s*(network|line)\\s*:\\s*(\\d+)\\s*\\}\\}")
private val tokens = Regex("<(/?)([A-Za-z][A-Za-z0-9]*)([^>]*)>|<[^>]*>|[^<]+")
private val href = Regex("href=\"([^\"]*)\"")
private val start = Regex("start=\"(\\d+)\"")
private val whitespace = Regex("[ \\t\\r\\n]+")

/**
 * Lit ce que produit l'éditeur du site (`rich-text-editor.tsx`) : paragraphes, listes, gras, italique, souligné et
 * liens. Des autres balises, seul le texte est gardé.
 */
private class RichTextParser {
	private class Items(val isOrdered: Boolean, var next: Int)

	val blocks = mutableListOf<RichTextBlock>()
	private var parts = mutableListOf<RichTextPart>()
	private var marker: String? = null
	private val lists = mutableListOf<Items>()
	private val styles = mutableListOf<String>()
	private var link: String? = null

	fun read(tag: String, isClosing: Boolean, attributes: String) {
		when (tag) {
			"br" -> append("\n")
			"a" -> link = if (isClosing) null else href.find(attributes)?.groupValues?.get(1)?.decodingEntities()
			"strong", "b", "em", "i", "u" ->
				if (isClosing) styles.lastIndexOf(tag).let { if (it >= 0) styles.removeAt(it) } else styles += tag
			"ul", "ol" -> {
				endBlock()
				if (isClosing) {
					if (lists.isNotEmpty()) lists.removeAt(lists.lastIndex)
				} else {
					lists += Items(isOrdered = tag == "ol", next = start.find(attributes)?.groupValues?.get(1)?.toIntOrNull() ?: 1)
				}
			}
			"li" -> {
				endBlock()
				marker = lists.lastOrNull()?.takeIf { !isClosing }?.let { if (it.isOrdered) "${it.next++}." else "•" }
			}
			"p", "div", "h1", "h2", "h3", "h4", "h5", "h6" -> endBlock()
		}
	}

	fun read(html: String) {
		// Un retour à la ligne du code HTML n'est qu'une espace.
		val text = html.replace(whitespace, " ").decodingEntities()
		var end = 0
		for (match in embeds.findAll(text)) {
			val id = match.groupValues[2].toIntOrNull() ?: continue
			append(text.substring(end, match.range.first))
			parts += if (match.groupValues[1] == "line") RichTextPart.LineEmbed(id) else RichTextPart.NetworkEmbed(id)
			end = match.range.last + 1
		}
		append(text.substring(end))
	}

	private fun append(string: String) {
		val text = if (parts.isEmpty()) string.trimStart() else string
		if (text.isEmpty()) return
		parts += RichTextPart.Words(
			text,
			isBold = "strong" in styles || "b" in styles,
			isItalic = "em" in styles || "i" in styles,
			isUnderlined = "u" in styles,
			link = link,
		)
	}

	/** Un paragraphe vide ne laisse pas de trace, comme sur le site. */
	fun endBlock() {
		while (true) {
			val last = parts.lastOrNull() as? RichTextPart.Words ?: break
			val text = last.text.trimEnd()
			parts.removeAt(parts.lastIndex)
			if (text.isEmpty()) continue
			parts += last.copy(text = text)
			break
		}
		if (parts.isEmpty()) return
		blocks += RichTextBlock(parts, marker, lists.size)
		parts = mutableListOf()
		marker = null
	}
}

fun String.richText(): List<RichTextBlock> {
	val parser = RichTextParser()
	for (match in tokens.findAll(this)) {
		val (slash, tag, attributes) = match.destructured
		if (tag.isNotEmpty()) {
			parser.read(tag.lowercase(), isClosing = slash.isNotEmpty(), attributes)
		} else if (!match.value.startsWith("<")) {
			parser.read(match.value)
		}
	}
	parser.endBlock()
	return parser.blocks
}

private val maximumWidth = 88.dp

/** Texte d'un contributeur, où logos de réseaux et pictogrammes de lignes prennent la place de leurs citations. */
@Composable
fun RichText(html: String, style: TextStyle) {
	val catalog = LocalModel.current.catalog
	val blocks = remember(html) { html.richText() }
	LaunchedEffect(blocks) {
		catalog.ensureLines(blocks.flatMap { it.parts }.filterIsInstance<RichTextPart.LineEmbed>().map { it.id })
	}

	val indent = with(LocalDensity.current) { 20.sp.toDp() }
	Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
		for (block in blocks) {
			if (block.depth == 0) {
				Paragraph(block.parts, style)
			} else {
				Row(Modifier.padding(start = indent * (block.depth - 1))) {
					Text(block.marker.orEmpty(), Modifier.widthIn(min = indent).alignByBaseline(), style = style)
					Paragraph(block.parts, style, Modifier.weight(1f).alignByBaseline())
				}
			}
		}
	}
}

@Composable
private fun Paragraph(parts: List<RichTextPart>, style: TextStyle, modifier: Modifier = Modifier) {
	val catalog = LocalModel.current.catalog
	val context = LocalContext.current
	val linkStyles = TextLinkStyles(SpanStyle(color = scheme.primary, textDecoration = TextDecoration.Underline))
	val height = with(LocalDensity.current) { 22.sp.toDp() }
	val pictures = HashMap<String, InlineTextContent>()
	val text = AnnotatedString.Builder()

	/** À défaut d'image, la citation s'écrit en toutes lettres. */
	fun cite(name: String, picture: InlineTextContent?) {
		if (picture == null) {
			text.withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(name) }
			return
		}
		val id = "${pictures.size}"
		pictures[id] = picture
		text.appendInlineContent(id, name)
	}
	parts.forEachIndexed { index, part ->
		key(index) {
			when (part) {
				is RichTextPart.Words -> text.withStyle(part.style) {
					if (part.link == null) {
						append(part.text)
					} else {
						withLink(LinkAnnotation.Url(part.link, linkStyles) { context.browse(part.link) }) { append(part.text) }
					}
				}
				is RichTextPart.LineEmbed -> {
					val line = catalog.line(part.id)
					cite(line?.number ?: string(R.string.embed_line), line?.let { linePicture(it, height) })
				}
				is RichTextPart.NetworkEmbed -> {
					val network = catalog.network(part.id)
					cite(network?.name ?: string(R.string.embed_network), network?.let { networkPicture(it, height) })
				}
			}
		}
	}
	// L'interligne d'un style est fixe : sans cela, les pictogrammes de deux lignes voisines se toucheraient.
	Text(
		text.toAnnotatedString(),
		modifier,
		inlineContent = pictures,
		style = if (pictures.isEmpty()) style else style.copy(lineHeight = 27.sp),
	)
}

private val RichTextPart.Words.style: SpanStyle
	get() = SpanStyle(
		fontWeight = if (isBold) FontWeight.Bold else null,
		fontStyle = if (isItalic) FontStyle.Italic else null,
		textDecoration = if (isUnderlined) TextDecoration.Underline else null,
	)

/** La place d'une image dans un texte se réserve avant qu'elle y soit dessinée. */
@Composable
private fun picture(width: Dp, height: Dp, content: @Composable () -> Unit): InlineTextContent = with(LocalDensity.current) {
	InlineTextContent(Placeholder(width.toSp(), height.toSp(), PlaceholderVerticalAlign.TextCenter)) { content() }
}

@Composable
private fun linePicture(line: Line, height: Dp): InlineTextContent =
	picture(lineBadgeWidth(line, height, maximumWidth), height) { LineBadge(line, height, maximumWidth) }

@Composable
private fun networkPicture(network: Network, height: Dp): InlineTextContent? {
	val logo = network.logoHref(palette.isDark)?.let { rememberRemoteImage(it).value } ?: return null
	return picture(logo.widthAt(height).coerceAtMost(maximumWidth), height) { NetworkLogo(network, Modifier.fillMaxSize()) }
}

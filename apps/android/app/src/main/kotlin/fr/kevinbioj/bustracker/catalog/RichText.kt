package fr.kevinbioj.bustracker.catalog

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.support.plainText
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.rememberRemoteImage

/** Morceau du texte d'un contributeur, qui cite réseaux et lignes sous la forme `{{line:4}}` : voir `embeds.ts`. */
sealed interface RichTextPart {
	data class Words(val text: String) : RichTextPart
	data class NetworkEmbed(val id: Int) : RichTextPart
	data class LineEmbed(val id: Int) : RichTextPart
}

private val embeds = Regex("\\{\\{\\s*(network|line)\\s*:\\s*(\\d+)\\s*\\}\\}")

fun String.richText(): List<RichTextPart> {
	val text = plainText()
	val parts = mutableListOf<RichTextPart>()
	var end = 0
	fun addWords(until: Int) {
		if (until > end) parts += RichTextPart.Words(text.substring(end, until))
	}
	for (match in embeds.findAll(text)) {
		val id = match.groupValues[2].toIntOrNull() ?: continue
		addWords(match.range.first)
		parts += if (match.groupValues[1] == "line") RichTextPart.LineEmbed(id) else RichTextPart.NetworkEmbed(id)
		end = match.range.last + 1
	}
	addWords(text.length)
	return parts
}

private val maximumWidth = 88.dp

/** Texte d'un contributeur, où logos de réseaux et pictogrammes de lignes prennent la place de leurs citations. */
@Composable
fun RichText(html: String, style: TextStyle) {
	val catalog = LocalModel.current.catalog
	val parts = remember(html) { html.richText() }
	LaunchedEffect(parts) { catalog.ensureLines(parts.filterIsInstance<RichTextPart.LineEmbed>().map { it.id }) }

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
				is RichTextPart.Words -> text.append(part.text)
				is RichTextPart.LineEmbed -> {
					val line = catalog.line(part.id)
					cite(line?.number ?: "de la ligne", line?.let { linePicture(it, height) })
				}
				is RichTextPart.NetworkEmbed -> {
					val network = catalog.network(part.id)
					cite(network?.name ?: "du réseau", network?.let { networkPicture(it, height) })
				}
			}
		}
	}
	// L'interligne d'un style est fixe : sans cela, les pictogrammes de deux lignes voisines se toucheraient.
	Text(text.toAnnotatedString(), inlineContent = pictures, style = if (pictures.isEmpty()) style else style.copy(lineHeight = 27.sp))
}

/** La place d'une image dans un texte se réserve avant qu'elle y soit dessinée. */
@Composable
private fun picture(width: Dp, height: Dp, content: @Composable () -> Unit): InlineTextContent = with(LocalDensity.current) {
	InlineTextContent(Placeholder(width.toSp(), height.toSp(), PlaceholderVerticalAlign.TextCenter)) { content() }
}

@Composable
private fun linePicture(line: Line, height: Dp): InlineTextContent =
	picture(lineBadgeWidth(line, height, maximumWidth), height) { LineBadge(line, height, maximumWidth) }

/** Un réseau sans logo garde son nom. */
@Composable
private fun networkPicture(network: Network, height: Dp): InlineTextContent? {
	val logo = network.logoHref(palette.isDark)?.let { rememberRemoteImage(it).value } ?: return null
	return picture(logo.widthAt(height).coerceAtMost(maximumWidth), height) { NetworkLogo(network, Modifier.fillMaxSize()) }
}

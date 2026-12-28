package fr.kevinbioj.bustracker.support

import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import java.text.Normalizer
import java.util.Locale

fun counted(count: Int, singular: String, plural: String): String = "$count ${if (count < 2) singular else plural}"

/** Ordre naturel : « 2 » avant « 10 ». */
val naturalOrder: Comparator<String> by lazy {
	val collator = Collator.getInstance(Locale.FRANCE)
	(collator as? RuleBasedCollator)?.numericCollation = true
	Comparator { a, b -> collator.compare(a, b) }
}

private val diacritics = Regex("\\p{Mn}+")

/** Apostrophes droites : les claviers en saisissent de courbes, les noms publiés ont les deux. */
private fun String.folded(): String =
	Normalizer.normalize(this, Normalizer.Form.NFD).replace(diacritics, "").lowercase().replace('’', '\'')

/** Recherche insensible à la casse et aux accents. */
fun String.matches(query: String): Boolean {
	val text = folded()
	return query.split(" ").filter { it.isNotEmpty() }.all { it.folded() in text }
}

private val wordSeparators = Regex("[^\\p{L}\\p{N}]+")

private val elidedArticles = Regex("\\b[dl]'")

/**
 * Mots comparables d'un texte à l'autre, sans casse, accents ni ponctuation. Sans article élidé non plus : le « d » de
 * « d'agglomération » se confondrait avec la ligne D.
 */
fun String.searchWords(): List<String> = folded().replace(elidedArticles, "").split(wordSeparators).filter { it.isNotEmpty() }

fun String.capitalizedFirst(): String = replaceFirstChar { it.titlecase(Locale.FRANCE) }

private val htmlBreaks = Regex("<(br|/p|/li|/h\\d|/div)[^>]*>", RegexOption.IGNORE_CASE)
private val htmlItems = Regex("<li[^>]*>", RegexOption.IGNORE_CASE)
private val htmlTags = Regex("<[^>]+>")
private val numericEntities = Regex("&#(\\d+);")
private val emptyLines = Regex("\n{3,}")
private val namedEntities = listOf(
	"&nbsp;" to "\u00A0", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&apos;" to "'", "&rsquo;" to "’",
	"&eacute;" to "é", "&egrave;" to "è", "&agrave;" to "à", "&ecirc;" to "ê", "&ccedil;" to "ç", "&ocirc;" to "ô",
	"&euro;" to "€",
	// En dernier : « &amp;lt; » désigne le texte « &lt; ».
	"&amp;" to "&",
)

/** Texte d'un contenu HTML venu d'un producteur ou d'un contributeur. */
fun String.plainText(): String =
	replace(htmlBreaks, "\n").replace(htmlItems, "• ").replace(htmlTags, "").decodingEntities().replace(emptyLines, "\n\n").trim()

fun String.decodingEntities(): String {
	val text = replace(numericEntities) { match ->
		match.groupValues[1].toIntOrNull()?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: ""
	}
	return namedEntities.fold(text) { decoded, (entity, character) -> decoded.replace(entity, character) }
}

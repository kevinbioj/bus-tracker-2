package fr.kevinbioj.bustracker.support

import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import androidx.compose.ui.graphics.Color
import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object APIDate {
	private val formatters = HashMap<String, DateTimeFormatter>()

	/** L'API renvoie tantôt de l'ISO 8601, tantôt un `Temporal.ZonedDateTime` (`…+01:00[Europe/Paris]`). */
	fun parse(value: String): Instant? =
		runCatching { OffsetDateTime.parse(value.substringBefore('[')).toInstant() }.getOrNull()

	/** Heure locale de l'arrêt, telle qu'écrite : la convertir donnerait celle du visiteur. */
	fun localTime(value: String): String = value.drop(11).take(5)

	fun time(value: String?, zone: ZoneId): String =
		value?.let(::parse)?.let { format(it, "HH:mm", zone) } ?: "--:--"

	fun format(date: Instant, pattern: String, zone: ZoneId = ZoneId.systemDefault()): String =
		formatter(pattern).format(date.atZone(zone))

	/** Jour (`2026-12-23`) ou mois (`2026-12`) écrit en toutes lettres. */
	fun longLabel(value: String, pattern: String): String {
		val date = runCatching {
			if (value.length == 7) YearMonth.parse(value).atDay(1) else LocalDate.parse(value)
		}.getOrNull()
		return date?.let { formatter(pattern).format(it) } ?: value
	}

	private fun formatter(pattern: String) =
		synchronized(formatters) { formatters.getOrPut(pattern) { DateTimeFormatter.ofPattern(pattern, Locale.FRANCE) } }
}

/** Temps restant avant un passage ; [imminent] s'il est à moins d'une minute. */
fun countdown(time: String, now: Instant, imminent: String): String {
	val minutes = minutesBetween(now, APIDate.parse(time) ?: return "—")
	return when {
		minutes < 1 -> imminent
		minutes < 60 -> "$minutes min"
		else -> "${minutes / 60}h${(minutes % 60).toString().padStart(2, '0')}"
	}
}

fun minutesBetween(start: Instant, end: Instant): Long = Duration.between(start, end).seconds / 60

fun counted(count: Int, singular: String, plural: String): String = "$count ${if (count < 2) singular else plural}"

/** Ordre naturel : « 2 » avant « 10 ». */
val naturalOrder: Comparator<String> by lazy {
	val collator = Collator.getInstance(Locale.FRANCE)
	(collator as? RuleBasedCollator)?.numericCollation = true
	Comparator { a, b -> collator.compare(a, b) }
}

/** Couleur ARGB d'un code hexadécimal, avec ou sans croisillon. */
fun parseHex(hex: String?): Int? {
	var digits = hex?.removePrefix("#") ?: return null
	if (digits.length == 3) digits = digits.map { "$it$it" }.joinToString("")
	if (digits.length != 6) return null
	return digits.toIntOrNull(16)?.or(0xFF000000.toInt())
}

fun hexColor(hex: String?): Color? = parseHex(hex)?.let { Color(it) }

private val diacritics = Regex("\\p{Mn}+")

private fun String.folded(): String = Normalizer.normalize(this, Normalizer.Form.NFD).replace(diacritics, "").lowercase()

/** Recherche insensible à la casse et aux accents. */
fun String.matches(query: String): Boolean {
	val text = folded()
	return query.split(" ").filter { it.isNotEmpty() }.all { it.folded() in text }
}

fun String.capitalizedFirst(): String = replaceFirstChar { it.titlecase(Locale.FRANCE) }

private val htmlBreaks = Regex("<(br|/p|/li|/h\\d|/div)[^>]*>", RegexOption.IGNORE_CASE)
private val htmlItems = Regex("<li[^>]*>", RegexOption.IGNORE_CASE)
private val htmlTags = Regex("<[^>]+>")
private val lineMentions = Regex("\\{\\{line:(\\d+)\\}\\}")
private val otherMentions = Regex("\\{\\{[^}]+\\}\\}")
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
fun String.plainText(line: (Int) -> String? = { null }): String {
	var text = replace(htmlBreaks, "\n").replace(htmlItems, "• ").replace(htmlTags, "")
		.replace(lineMentions) { match -> match.groupValues[1].toIntOrNull()?.let(line) ?: "de la ligne" }
		.replace(otherMentions, "")
		.replace(numericEntities) { match ->
			match.groupValues[1].toIntOrNull()?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: ""
		}
	for ((entity, character) in namedEntities) text = text.replace(entity, character)
	return text.replace(emptyLines, "\n\n").trim()
}

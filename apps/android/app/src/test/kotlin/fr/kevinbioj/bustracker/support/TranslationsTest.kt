package fr.kevinbioj.bustracker.support

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TranslationsTest {
	private val placeholder = Regex("%(\\d\\$)?[sd]")

	@get:Rule
	val language = InterfaceLanguage("values-de")

	private fun placeholders(folder: String): Map<String, List<String>> =
		Regex("<(string|plurals) name=\"(\\w+)\"(?! translatable=\"false\")[^>]*>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL)
			.findAll(File("src/main/res/$folder/strings.xml").readText())
			.associate { match -> match.groupValues[2] to placeholder.findAll(match.groupValues[3]).map { it.value }.sorted().toList() }

	@Test
	fun `chaque langue traduit tous les textes, avec les mêmes paramètres`() {
		val french = placeholders("values")
		assertEquals(french, placeholders("values-en"))
		assertEquals(french, placeholders("values-de"))
	}

	@Test
	fun `les dates suivent la langue`() {
		val date = Instant.parse("2026-12-23T13:05:00Z")
		assertEquals("23.12.2026", date.day(ZoneOffset.UTC))
		assertEquals("Dezember 2026", monthLabel("2026-12"))
	}
}

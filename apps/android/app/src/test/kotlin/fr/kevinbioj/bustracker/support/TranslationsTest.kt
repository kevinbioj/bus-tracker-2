package fr.kevinbioj.bustracker.support

import fr.kevinbioj.bustracker.R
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
			.associate { match -> match.groupValues[2] to placeholder.findAll(match.groupValues[3]).map { it.value }.toList() }

	@Test
	fun `chaque langue traduit tous les textes, avec les mêmes paramètres`() {
		val french = placeholders("values")
		assertEquals(french, placeholders("values-en"))
		assertEquals(french, placeholders("values-de"))
	}

	@Test
	fun `textes, pluriels et dates suivent la langue`() {
		val date = Instant.parse("2026-12-23T13:05:00Z")
		assertEquals("Offline seit dem 23.12. um 13:05", string(R.string.offline_since_date_time, date.format(string(R.string.day_month_pattern), ZoneOffset.UTC), "13:05"))
		assertEquals("1 Fahrzeug online", plural(R.plurals.vehicles_online, 1))
		assertEquals("0/2 Fahrzeuge im Einsatz", plural(R.plurals.vehicles_in_service, 2, 0, 2))
		assertEquals("23.12.2026", date.day(ZoneOffset.UTC))
		assertEquals("Dezember 2026", monthLabel("2026-12"))
	}
}

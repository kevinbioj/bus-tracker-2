package fr.kevinbioj.bustracker

import fr.kevinbioj.bustracker.support.APIDate
import fr.kevinbioj.bustracker.support.countdown
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.support.parseHex
import fr.kevinbioj.bustracker.support.plainText
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattingTest {
	private val paris = ZoneId.of("Europe/Paris")

	@Test
	fun `dates de l'API, dans toutes leurs écritures`() {
		val expected = Instant.parse("2026-12-23T13:05:00Z")
		assertEquals(expected, APIDate.parse("2026-12-23T14:05:00+01:00[Europe/Paris]"))
		assertEquals(expected, APIDate.parse("2026-12-23T13:05:00Z"))
		assertEquals(expected.plusNanos(123_456_789), APIDate.parse("2026-12-23T14:05:00.123456789+01:00[Europe/Paris]"))
		assertNull(APIDate.parse("demain"))
	}

	@Test
	fun `l'heure d'un arrêt reste la sienne, celle d'un instant suit le réseau`() {
		assertEquals("14:05", APIDate.localTime("2026-12-23T14:05:00+01:00[Europe/Paris]"))
		assertEquals("14:05", APIDate.time("2026-12-23T13:05:00Z", paris))
		assertEquals("--:--", APIDate.time(null, paris))
	}

	@Test
	fun `libellés de période`() {
		assertEquals("décembre 2026", APIDate.longLabel("2026-12", "MMMM yyyy"))
		assertEquals("23", APIDate.longLabel("2026-12-23", "d"))
	}

	@Test
	fun `compte à rebours`() {
		val now = Instant.parse("2026-12-23T13:00:30Z")
		fun at(time: String) = countdown("2026-12-23T${time}Z", now, imminent = "Imminent")
		assertEquals("Imminent", at("13:01:29"))
		assertEquals("1 min", at("13:01:30"))
		assertEquals("59 min", at("13:59:30"))
		assertEquals("1h05", at("14:05:30"))
		assertEquals("Imminent", at("12:50:00"))
		assertEquals("—", countdown("?", now, imminent = "Imminent"))
	}

	@Test
	fun `recherche par mots, sans casse ni accents`() {
		assertTrue("Réseau Astuce Rouen".matches("ROUEN reseau"))
		assertFalse("Réseau Astuce Rouen".matches("rouen lyon"))
	}

	@Test
	fun `texte des contenus HTML`() {
		assertEquals("• un\n• deux", "<ul><li>un</li><li>deux</li></ul>".plainText())
		assertEquals("Ligne F1 & l’été", "Ligne {{line:4}} &amp; l&rsquo;&#233;t&eacute;".plainText { "F1" })
		// Un texte échappé deux fois ne redevient pas une balise.
		assertEquals("&lt;", "&amp;lt;".plainText())
	}

	@Test
	fun couleurs() {
		assertEquals(0xFF8B1A4B.toInt(), parseHex("#8B1A4B"))
		assertEquals(0xFFFFEEAA.toInt(), parseHex("fea"))
		assertNull(parseHex("rouge"))
	}
}

package fr.kevinbioj.bustracker.support

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampTest {
	private val paris = ZoneId.of("Europe/Paris")

	@Test
	fun `dates de l'API, dans toutes leurs écritures`() {
		val expected = Instant.parse("2026-12-23T13:05:00Z")
		assertEquals(expected, Timestamp.parse("2026-12-23T14:05:00+01:00[Europe/Paris]").instant)
		assertEquals(expected, Timestamp.parse("2026-12-23T13:05:00Z").instant)
		assertEquals(expected.plusNanos(123_456_789), Timestamp.parse("2026-12-23T14:05:00.123456789+01:00[Europe/Paris]").instant)
	}

	@Test
	fun `l'heure d'un arrêt reste la sienne, celle d'un instant suit le réseau`() {
		assertEquals("08:05", Timestamp.parse("2026-12-23T08:05:00-05:00[America/New_York]").localTime)
		assertEquals("14:05", Timestamp.parse("2026-12-23T13:05:00Z").time(paris))
		assertEquals("--:--", (null as Timestamp?).time(paris))
	}

	@Test
	fun `libellés de période`() {
		assertEquals("Décembre 2026", monthLabel("2026-12"))
		assertEquals("mer.", weekday("2026-12-23"))
		assertEquals("23", dayNumber("2026-12-23"))
	}

	@Test
	fun `compte à rebours`() {
		val now = Instant.parse("2026-12-23T13:00:30Z")
		fun at(time: String, format: TimeFormat = TimeFormat.RELATIVE) =
			Timestamp.parse("2026-12-23T${time}Z").label(format, now, imminent = "Imminent")
		assertEquals("Imminent", at("13:01:29"))
		assertEquals("1 min", at("13:01:30"))
		assertEquals("59 min", at("13:59:30"))
		assertEquals("1h05", at("14:05:30"))
		assertEquals("Imminent", at("12:50:00"))
		assertEquals("12:50", at("12:50:00", format = TimeFormat.ABSOLUTE))
		assertEquals("59 min", at("14:00:29", format = TimeFormat.AUTO))
		assertEquals("14:00", at("14:00:30", format = TimeFormat.AUTO))
		assertEquals("Imminent", at("12:50:00", format = TimeFormat.AUTO))
	}

	@Test
	fun `le format automatique passe à l'heure dès une heure d'écart, avant comme après`() {
		val now = Instant.parse("2026-12-23T13:00:00Z")
		assertFalse(TimeFormat.AUTO.isAbsolute(now.plusSeconds(3599), now))
		assertTrue(TimeFormat.AUTO.isAbsolute(now.plusSeconds(3600), now))
		assertFalse(TimeFormat.AUTO.isAbsolute(now.minusSeconds(3599), now))
		assertTrue(TimeFormat.AUTO.isAbsolute(now.minusSeconds(3600), now))
	}
}

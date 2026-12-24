package fr.kevinbioj.bustracker.support

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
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
		fun at(time: String, isAbsolute: Boolean = false) =
			Timestamp.parse("2026-12-23T${time}Z").label(isAbsolute, now, imminent = "Imminent")
		assertEquals("Imminent", at("13:01:29"))
		assertEquals("1 min", at("13:01:30"))
		assertEquals("59 min", at("13:59:30"))
		assertEquals("1h05", at("14:05:30"))
		assertEquals("Imminent", at("12:50:00"))
		assertEquals("12:50", at("12:50:00", isAbsolute = true))
	}
}

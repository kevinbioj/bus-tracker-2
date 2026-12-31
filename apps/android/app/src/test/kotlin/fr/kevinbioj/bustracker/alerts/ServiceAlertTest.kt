package fr.kevinbioj.bustracker.alerts

import fr.kevinbioj.bustracker.support.InterfaceLanguage
import fr.kevinbioj.bustracker.support.json
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class ServiceAlertTest {
	@get:Rule
	val language = InterfaceLanguage()

	private fun alert(extra: String) = json.decodeFromString<ServiceAlert>(
		"""{ "id": "1", "informedEntities": [], "header": [{ "text": "Travaux" }],
			"description": [{ "text": "<p>Plan : <img src='https://exemple.fr/a.png'></p>", "language": "fr" }] $extra }""",
	)

	@Test
	fun `image d'une info trafic, sans jamais interpréter sa description`() {
		val alert = alert(
			""", "image": [
				{ "url": "https://exemple.fr/en.png", "mediaType": "image/png", "language": "en" },
				{ "url": "http://exemple.fr/fr.png", "mediaType": "image/png", "language": "fr" }
			]""",
		)
		assertEquals("https://exemple.fr/fr.png", alert.imageHref)
		assertNull(alert("").imageHref)
	}

	@Test
	fun `la période affichée est celle en cours, à défaut la prochaine, jamais une période passée`() {
		val alert = alert(
			""", "impactPeriods": [], "activePeriods": [
				{ "start": "2026-01-01T00:00:00Z", "end": "2026-02-01T00:00:00Z" },
				{ "start": "2026-09-01T00:00:00Z", "end": "2026-10-01T00:00:00Z" },
				{ "start": "2026-06-01T00:00:00Z", "end": "2026-07-01T00:00:00Z" }
			]""",
		)
		fun startAt(now: String) = alert.period(Instant.parse(now))?.start?.instant?.toString()
		assertEquals("2026-01-01T00:00:00Z", startAt("2026-01-15T00:00:00Z"))
		assertEquals("2026-06-01T00:00:00Z", startAt("2026-04-01T00:00:00Z"))
		assertEquals("2026-09-01T00:00:00Z", startAt("2026-07-01T00:00:00Z"))
		assertNull(startAt("2026-10-01T00:00:00Z"))
		assertNull(alert("").period(Instant.EPOCH))
	}

	@Test
	fun `la fusion de plusieurs lignes trie par pertinence et garde la meilleure place d'une alerte commune`() {
		fun alert(id: String, relevance: String) = json.decodeFromString<ServiceAlert>("""{ "id": "$id", "header": [] $relevance }""")
		val merged = mergeAlerts(
			listOf(
				listOf(alert("a", """, "relevance": 80"""), alert("b", """, "relevance": 20""")),
				listOf(alert("b", """, "relevance": 90"""), alert("c", "")),
			),
		)
		assertEquals(listOf("b", "a", "c"), merged.map { it.id })
	}

	@Test
	fun `une date de producteur illisible n'invalide pas l'alerte`() {
		val period = alert(""", "activePeriods": [{ "start": "2026-12-24", "end": "2026-12-25T00:00:00Z" }]""").period(Instant.EPOCH)
		assertNull(period?.start)
		assertEquals("2026-12-25T00:00:00Z", period?.end?.instant?.toString())
	}
}

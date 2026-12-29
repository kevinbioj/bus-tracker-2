package fr.kevinbioj.bustracker.stops

import fr.kevinbioj.bustracker.support.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StopResultTest {
	private fun decode(lines: String) =
		json.decodeFromString<StopResult>("""{"ref":"q","name":"Gare-Rue Verte","networks":[{"id":1,"lines":[$lines]}]}""")

	private fun rows(stop: StopResult) = stop.services.map { Triple(it.line.number, it.destination, it.isInbound) }

	@Test
	fun `un rang par ligne et par direction`() {
		val stop = decode(
			"""{"id":1,"number":"Métro","directions":[
				{"direction":"OUTBOUND","destinations":["Georges Braque","Technopôle"]},
				{"direction":"INBOUND","destinations":["Boulingrin B","Boulingrin C"]}]},
			{"id":2,"number":"F2","directions":[{"destinations":["Tamarelle"]}]}""",
		)
		assertTrue(stop.hasDestinations)
		assertEquals(
			listOf(
				Triple("Métro", "Georges Braque / Technopôle", false),
				Triple("Métro", "Boulingrin", true),
				Triple("F2", "Tamarelle", false),
			),
			rows(stop),
		)
	}

	@Test
	fun `une station ne donne que ses lignes`() {
		val stop = decode("""{"id":2,"number":"F2"}""")
		assertFalse(stop.hasDestinations)
		assertEquals(listOf(Triple("F2", "", false)), rows(stop))
	}

	@Test
	fun `une lettre sans pendant fait partie du nom`() {
		assertEquals(
			mapOf("La Gardette Tram A" to "La Gardette Tram A", "Campus 2" to "Campus 2"),
			terminusNames(listOf("La Gardette Tram A", "Campus 2")),
		)
	}
}

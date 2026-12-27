package fr.kevinbioj.bustracker.catalog

import fr.kevinbioj.bustracker.support.json
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkTest {
	private fun request(network: String, query: String, authority: String? = null) =
		Network(id = 1, name = network, authority = authority, hasVehiclesFeature = true).requestIn(query)

	@Test
	fun `ce qui est demandé au réseau nommé`() {
		assertEquals("15", request("LiA", "LiA 15"))
		assertEquals("15", request("LiA", "15 lia"))
		assertEquals("t1", request("Réseau Astuce", "astuce T1"))
		assertEquals("fast 2", request("Réseau Astuce", "reseau astuce Fast 2"))
		assertEquals("3", request("Arv'i", "Arv'i 3"))
	}

	@Test
	fun `réseau nommé par son autorité`() {
		val lyon = "SYTRAL – Métropole de Lyon"
		assertEquals("t1", request("TCL", "T1 Lyon", lyon))
		assertEquals("t1", request("TCL", "T1 Lyon Métropole", lyon))
		assertEquals("t1", request("TCL", "TCL T1", lyon))
		assertNull(request("TCL", "Lyon", lyon))
		assertEquals("15", request("LiA", "15 Le Havre", "Le Havre"))
	}

	@Test
	fun `un mot générique ne nomme aucun réseau`() {
		assertNull(request("TCL", "T1 métropole", "SYTRAL – Métropole de Lyon"))
		assertNull(request("Tramway", "T4 Île-de-France", "Île-de-France Mobilités"))
		assertNull(request("MAT", "3 Saint-Brieuc", "Saint-Malo Agglomération"))
	}

	@Test
	fun `un article élidé n'est pas une ligne`() {
		val blois = "Communauté d'agglomération de Blois"
		assertEquals("d", request("Azalys", "D Blois", blois))
		assertEquals("d", request("Azalys", "communauté d'agglomération de Blois D", blois))
		assertEquals("12", request("Lignes d'Azur", "12 Côte d’Azur", "Métropole Nice Côte d'Azur"))
	}

	@Test
	fun `réseau livré par l'API, champs inconnus compris`() {
		val network = json.decodeFromString<Network>(
			"""{"id":3,"ref":"LIA","name":"LiA","hasVehiclesFeature":true,"activityLevel":"SECONDS","timezone":"Mars/Olympus",
			"lines":[{"id":8,"number":"8","type":"HOVERCRAFT","updatedAt":null}]}""",
		)
		assertEquals(ActivityLevel.LINE, network.activityLevel)
		assertEquals(ZoneId.systemDefault(), network.zone)
		assertEquals(listOf(8), network.lines?.map { it.id })
	}

	@Test
	fun `aucune demande au réseau`() {
		assertNull(request("LiA", "15"))
		assertNull(request("LiA", "Astuce 15"))
		assertNull(request("LiA", "LiA"))
		assertNull(request("LiA", "Liane 15"))
		assertNull(request("Rémi en Loiret", "en 15"))
	}
}

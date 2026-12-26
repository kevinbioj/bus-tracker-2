package fr.kevinbioj.bustracker.catalog

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkTest {
	private fun request(network: String, query: String) = Network(id = 1, name = network, hasVehiclesFeature = true).requestIn(query)

	@Test
	fun `ce qui est demandé au réseau nommé`() {
		assertEquals("15", request("LiA", "LiA 15"))
		assertEquals("15", request("LiA", "15 lia"))
		assertEquals("t1", request("Réseau Astuce", "astuce T1"))
		assertEquals("fast 2", request("Réseau Astuce", "reseau astuce Fast 2"))
		assertEquals("3", request("Arv'i", "Arv'i 3"))
	}

	@Test
	fun `réseau livré par l'API`() {
		assertEquals("LiA", Json.decodeFromString<Network>("""{"id":3,"name":"LiA","hasVehiclesFeature":true}""").name)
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

package fr.kevinbioj.bustracker.filter

import org.junit.Assert.assertEquals
import org.junit.Test

class MapFilterTest {
	@Test
	fun `les mêmes lignes font le même filtre, sans dépasser ce que le serveur accepte`() {
		assertEquals(MapFilter(1, listOf(8, 9)), MapFilter(1, listOf(9, 8, 9)))
		assertEquals(50, MapFilter(1, (1..80).toList()).lineIds.size)
	}
}
